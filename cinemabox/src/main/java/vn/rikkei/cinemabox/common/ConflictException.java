package vn.rikkei.cinemabox.common;

/** Ném ra khi xung đột dữ liệu hoặc trạng thái (409). */
public class ConflictException extends RuntimeException {

    private final String error;

    public ConflictException(String message) {
        this("CONFLICT", message);
    }

    public ConflictException(String error, String message) {
        super(message);
        this.error = error;
    }

    public String getError() {
        return error;
    }
}
