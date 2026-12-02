package kotorossa;

import java.util.List;

public interface EntryStore {
    Entry add(Kind kind, String title, Priority priority, long authorId);

    List<Entry> open(Kind kind);

    void markDone(long id, Kind kind);
}
