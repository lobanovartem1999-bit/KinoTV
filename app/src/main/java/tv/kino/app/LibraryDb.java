package tv.kino.app;

import android.content.Context;
import androidx.annotation.NonNull;
import androidx.room.*;

/** Public catalogue metadata and compressed poster bytes. No playback URLs or searches. */
@Database(entities={LibraryDb.Entry.class}, version=1, exportSchema=false)
public abstract class LibraryDb extends RoomDatabase {
    @Entity(tableName="entries", indices={@Index({"kind","stamp"})})
    public static class Entry {
        @PrimaryKey @NonNull public String url="";
        public String kind;
        public long stamp;
        public byte[] body;
    }
    @Dao public interface Store {
        @Query("SELECT * FROM entries WHERE url=:url AND stamp BETWEEN :since AND :now")
        Entry get(String url,long since,long now);
        @Insert(onConflict=OnConflictStrategy.REPLACE) void put(Entry entry);
        @Query("DELETE FROM entries WHERE url IN (SELECT url FROM entries WHERE kind=:kind ORDER BY stamp DESC LIMIT -1 OFFSET :count)")
        void trim(String kind,int count);
        @Transaction
        default void save(Entry entry,int limit){
            put(entry);
            trim(entry.kind,limit);
        }
        @Query("DELETE FROM entries") void clear();
    }
    public abstract Store store();
    private static LibraryDb db;
    static synchronized Store open(Context context){
        if(db==null)db=Room.databaseBuilder(context.getApplicationContext(),LibraryDb.class,"catalog.db").build();
        return db.store();
    }
}
