package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createShowtime(long price, int availableSeats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 0));
        s.setPrice(price);
        s.setAvailableSeats(availableSeats);
        return showtimeRepository.saveAndFlush(s);
    }

    @Test
    void datVeThanhCongKhachStandardVaTruGhe() throws Exception {
        Showtime st = createShowtime(80_000L, 10);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 2}
                                """.formatted(st.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.customerId").value(2))
                .andExpect(jsonPath("$.showtimeId").value(st.getId()))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(160_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        Showtime reloaded = showtimeRepository.findById(st.getId()).orElseThrow();
        assertThat(reloaded.getAvailableSeats()).isEqualTo(8);
    }

    @Test
    void datVeKhachGoldDuocGiam15PhanTramLamTronXuong() throws Exception {
        Showtime st = createShowtime(100_001L, 5);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 1, "showtimeId": %d, "quantity": 1}
                                """.formatted(st.getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(85_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void thanhToanTuChoiThiTra402VaHoanTacDuLieu() throws Exception {
        Showtime st = createShowtime(250_000L, 12);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 5}
                                """.formatted(st.getId())))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        Showtime reloaded = showtimeRepository.findById(st.getId()).orElseThrow();
        assertThat(reloaded.getAvailableSeats()).isEqualTo(12);

        long bookingsForShowtime = bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(st.getId()))
                .count();
        assertThat(bookingsForShowtime).isZero();
    }

    @Test
    void datVeQuaSoGheConLaiTra409NotEnoughSeats() throws Exception {
        Showtime st = createShowtime(90_000L, 2);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 3}
                                """.formatted(st.getId())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        Showtime reloaded = showtimeRepository.findById(st.getId()).orElseThrow();
        assertThat(reloaded.getAvailableSeats()).isEqualTo(2);
    }

    @Test
    void datVeSaiDuLieuTra400ValidationFailedVa404KhiKhongTonTai() throws Exception {
        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": null, "showtimeId": 1, "quantity": 9}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details").isNotEmpty());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 9999, "showtimeId": 1, "quantity": 1}
                                """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void huyVeConfirmedHoanGheVaHuyLaiTra409InvalidState() throws Exception {
        Showtime st = createShowtime(100_000L, 10);

        MvcResult created = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"customerId": 2, "showtimeId": %d, "quantity": 3}
                                """.formatted(st.getId())))
                .andExpect(status().isCreated())
                .andReturn();

        String json = created.getResponse().getContentAsString();
        Long bookingId = Long.valueOf(json.replaceAll(".*\"id\":(\\d+).*", "$1"));

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats())
                .isEqualTo(10);

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));

        mvc.perform(post("/api/bookings/99999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void rangBuocDbKhongChoPhepAvailableSeatsAm() {
        Showtime st = createShowtime(100_000L, 5);
        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE showtimes SET available_seats = -1 WHERE id = ?", st.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void datVeDongThoiKhongBanVuotSoGhe() throws Exception {
        int initialSeats = 10;
        Showtime st = createShowtime(50_000L, initialSeats);

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerId": 2, "showtimeId": %d, "quantity": 2}
                                        """.formatted(st.getId())))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        ready.await();
        start.countDown();

        int okCount = 0;
        int conflictCount = 0;
        for (Future<Integer> f : futures) {
            int code = f.get();
            if (code == 201) okCount++;
            else if (code == 409) conflictCount++;
        }
        pool.shutdown();

        assertThat(okCount).isEqualTo(5);
        assertThat(conflictCount).isEqualTo(15);

        Showtime reloaded = showtimeRepository.findById(st.getId()).orElseThrow();
        assertThat(reloaded.getAvailableSeats()).isEqualTo(0);

        List<Booking> confirmed = bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(st.getId()) && "CONFIRMED".equals(b.getStatus()))
                .toList();
        assertThat(confirmed).hasSize(5);
        assertThat(confirmed).allSatisfy(b -> assertThat(b.getPaymentRef()).isNotBlank());
        int sold = confirmed.stream().mapToInt(Booking::getQuantity).sum();
        assertThat(reloaded.getAvailableSeats() + sold).isEqualTo(initialSeats);
    }

    @Test
    void datVeDongThoiLanThanhToanTuChoiVanDungDuLieu() throws Exception {
        int initialSeats = 10;
        Showtime st = createShowtime(200_000L, initialSeats);

        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        // 4 request dat 6 ve (tong 1.200.000 > 1.000.000 -> tu choi thanh toan hoac khong du ghe)
        for (int i = 0; i < 4; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerId": 2, "showtimeId": %d, "quantity": 6}
                                        """.formatted(st.getId())))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
        }
        // 8 request hop le dat 2 ve (tong 400.000 <= 1.000.000)
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"customerId": 2, "showtimeId": %d, "quantity": 2}
                                        """.formatted(st.getId())))
                        .andReturn()
                        .getResponse()
                        .getStatus();
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        ready.await();
        start.countDown();

        int okCount = 0;
        for (Future<Integer> f : futures) {
            int code = f.get();
            assertThat(code).isIn(201, 402, 409);
            if (code == 201) okCount++;
        }
        pool.shutdown();

        assertThat(okCount).isEqualTo(5);
        Showtime reloaded = showtimeRepository.findById(st.getId()).orElseThrow();
        assertThat(reloaded.getAvailableSeats()).isEqualTo(0);

        List<Booking> confirmed = bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(st.getId()) && "CONFIRMED".equals(b.getStatus()))
                .toList();
        int sold = confirmed.stream().mapToInt(Booking::getQuantity).sum();
        assertThat(reloaded.getAvailableSeats() + sold).isEqualTo(initialSeats);
        assertThat(confirmed).allSatisfy(b -> assertThat(b.getPaymentRef()).isNotBlank());
    }
}
