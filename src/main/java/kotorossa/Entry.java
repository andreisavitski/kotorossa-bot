package kotorossa;

public record Entry(long id, Kind kind, String title, Priority priority, long authorId) {
}
