package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CustomerAndSqlTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private List<Map<String, Object>> runSqlFile(String relativePath) throws Exception {
        String sql = Files.readString(Path.of(relativePath), StandardCharsets.UTF_8);
        return jdbcTemplate.queryForList(sql);
    }

    @Test
    void f1BangPromotionsKiemTraRangBuoc() throws Exception {
        jdbcTemplate.execute("DROP TABLE IF EXISTS promotions");
        String ddl = Files.readString(Path.of("sql/fresher/f1_promotions.sql"), StandardCharsets.UTF_8);
        jdbcTemplate.execute(ddl);

        jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('SALE10', 10, NULL, '2026-12-01', '2026-12-31')");
        jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('M1_50', 50, 1, '2026-12-05', '2026-12-05')");

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('SALE10', 20, NULL, '2026-12-01', '2026-12-10')"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('BAD0', 0, NULL, '2026-12-01', '2026-12-10')"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('BAD51', 51, NULL, '2026-12-01', '2026-12-10')"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('BADDATE', 10, NULL, '2026-12-10', '2026-12-01')"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "INSERT INTO promotions (code, discount_percent, movie_id, valid_from, valid_to) VALUES ('BADMOVIE', 10, 9999, '2026-12-01', '2026-12-10')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void f2DoanhThuTheoPhongVaF3PhimBanChay() throws Exception {
        List<Map<String, Object>> f2 = runSqlFile("sql/fresher/f2_doanh_thu_theo_phong.sql");
        assertThat(f2).hasSize(4);
        assertThat(f2.get(0).keySet())
                .map(String::toLowerCase)
                .containsExactly("room_name", "so_suat", "doanh_thu");
        assertThat(f2)
                .extracting(r -> (String) (r.get("room_name") != null ? r.get("room_name") : r.get("ROOM_NAME")))
                .containsExactly("Phòng IMAX", "Phòng 1", "Phòng 3", "Phòng 2");

        List<Map<String, Object>> f3 = runSqlFile("sql/fresher/f3_phim_ban_chay.sql");
        assertThat(f3).isNotEmpty();
        assertThat(f3.get(0).keySet())
                .map(String::toLowerCase)
                .containsExactly("title", "so_luot_dat", "tong_ve");
    }

    @Test
    void internSqlVaGetBookingDetail() throws Exception {
        List<Map<String, Object>> i1 = runSqlFile("sql/intern/i1_phim_dai.sql");
        assertThat(i1).hasSize(3);
        assertThat(i1.get(0).keySet()).map(String::toLowerCase).containsExactly("title", "genre", "duration_min");
        assertThat(i1)
                .extracting(r -> (String) (r.get("title") != null ? r.get("title") : r.get("TITLE")))
                .containsExactly("Lời Hứa Năm Ấy", "Ba Chàng Ngốc Ở Đà Lạt", "Nụ Cười Mùa Thu");

        List<Map<String, Object>> i2 = runSqlFile("sql/intern/i2_suat_theo_gia.sql");
        assertThat(i2).hasSize(3);
        assertThat(i2.get(0).keySet()).map(String::toLowerCase).containsExactly("title", "room_name", "start_time", "price");
        assertThat(i2)
                .extracting(r -> (String) (r.get("title") != null ? r.get("title") : r.get("TITLE")))
                .containsExactly("Cuộc Đua Cuối Cùng", "Hành Tinh Cát Đỏ", "Ngôi Nhà Trong Sương");

        List<Map<String, Object>> i3 = runSqlFile("sql/intern/i3_ve_da_huy.sql");
        assertThat(i3).hasSize(2);
        assertThat(i3.get(0).keySet()).map(String::toLowerCase).containsExactly("booking_id", "full_name", "email", "title", "created_at");
        assertThat(i3)
                .extracting(r -> ((Number) (r.get("booking_id") != null ? r.get("booking_id") : r.get("BOOKING_ID"))).longValue())
                .containsExactly(8L, 3L);

        mvc.perform(get("/api/bookings/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(7))
                .andExpect(jsonPath("$.id").value(3))
                .andExpect(jsonPath("$.customerName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.movieTitle").value("Hành Tinh Cát Đỏ"))
                .andExpect(jsonPath("$.startTime").value("2026-12-04T20:30:00"))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalAmount").value(180000))
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        mvc.perform(get("/api/bookings/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void apiKhachHangTaoXemPhanTrangVaBaoLoi() throws Exception {
        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Trần Thị Thu",
                                  "email": "thu.tran.test@example.com",
                                  "phone": "0912345678"
                                }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value("thu.tran.test@example.com"))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "Trùng Email",
                                  "email": "thu.tran.test@example.com"
                                }
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "fullName": "   ",
                                  "email": "not-an-email",
                                  "phone": "12345",
                                  "memberLevel": "VIP"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details.length()").value(4));

        mvc.perform(get("/api/customers/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.fullName").value("Nguyễn Văn An"));

        mvc.perform(get("/api/customers/9999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(get("/api/customers?page=0&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.content.length()").value(5));

        mvc.perform(get("/api/customers?page=99&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isEmpty())
                .andExpect(jsonPath("$.totalElements").isNumber());

        mvc.perform(get("/api/customers?page=-1&size=5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=0&size=21"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(get("/api/customers?page=abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));

        mvc.perform(post("/api/customers")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }
}
