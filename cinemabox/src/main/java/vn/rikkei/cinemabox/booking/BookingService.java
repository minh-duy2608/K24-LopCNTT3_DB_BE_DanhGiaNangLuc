package vn.rikkei.cinemabox.booking;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import vn.rikkei.cinemabox.common.ConflictException;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;
    private final TransactionTemplate transactionTemplate;
    private final ConcurrentHashMap<Long, ReentrantLock> showtimeLocks = new ConcurrentHashMap<>();

    public BookingService(
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            PaymentGateway paymentGateway,
            PlatformTransactionManager transactionManager) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Transactional(readOnly = true)
    public BookingDetailResponse getById(Long id) {
        Booking booking = bookingRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));
        return BookingDetailResponse.from(booking);
    }

    public BookingResponse create(CreateBookingRequest req) {
        ReentrantLock lock = showtimeLocks.computeIfAbsent(req.showtimeId(), id -> new ReentrantLock());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> {
                Customer customer = customerRepository.findById(req.customerId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + req.customerId()));
                Showtime showtime = showtimeRepository.findByIdForUpdate(req.showtimeId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + req.showtimeId()));

                if (showtime.getAvailableSeats() < req.quantity()) {
                    throw new ConflictException("NOT_ENOUGH_SEATS", "Suất chiếu không còn đủ ghế trống");
                }

                long baseAmount = showtime.getPrice() * req.quantity();
                long totalAmount = "GOLD".equalsIgnoreCase(customer.getMemberLevel())
                        ? (baseAmount * 85L) / 100L
                        : baseAmount;

                // Trừ ghế trong transaction trước khi gọi thanh toán; nếu cổng thanh toán ném
                // PaymentFailedException (RuntimeException), transaction sẽ rollback hoàn toàn.
                showtime.setAvailableSeats(showtime.getAvailableSeats() - req.quantity());
                showtimeRepository.saveAndFlush(showtime);

                String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

                Booking booking = new Booking();
                booking.setCustomer(customer);
                booking.setShowtime(showtime);
                booking.setQuantity(req.quantity());
                booking.setTotalAmount(totalAmount);
                booking.setStatus("CONFIRMED");
                booking.setPaymentRef(paymentRef);

                Booking saved = bookingRepository.saveAndFlush(booking);
                return BookingResponse.from(saved);
            });
        } finally {
            lock.unlock();
        }
    }

    public BookingResponse cancel(Long id) {
        Long showtimeId = bookingRepository.findShowtimeIdById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));

        ReentrantLock lock = showtimeLocks.computeIfAbsent(showtimeId, k -> new ReentrantLock());
        lock.lock();
        try {
            return transactionTemplate.execute(status -> {
                Booking booking = bookingRepository.findByIdForUpdate(id)
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));

                if (!"CONFIRMED".equals(booking.getStatus())) {
                    throw new ConflictException("INVALID_STATE", "Vé không ở trạng thái CONFIRMED");
                }

                Showtime showtime = showtimeRepository.findByIdForUpdate(booking.getShowtime().getId())
                        .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu"));

                showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());
                booking.setStatus("CANCELLED");

                showtimeRepository.saveAndFlush(showtime);
                Booking saved = bookingRepository.saveAndFlush(booking);
                return BookingResponse.from(saved);
            });
        } finally {
            lock.unlock();
        }
    }
}
