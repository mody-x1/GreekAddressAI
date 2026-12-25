package gr.addressai

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity
data class Record(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val time: Long = System.currentTimeMillis(),
    val text: String,
    val verdict: String
)

@Dao
interface RecordDao {
    @Query("SELECT * FROM Record ORDER BY time DESC") fun all(): Flow<List<Record>>
    @Insert suspend fun add(record: Record)
    @Delete suspend fun delete(record: Record)
    @Query("DELETE FROM Record") suspend fun clear()
}

@Database(entities = [Record::class], version = 1, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun records(): RecordDao
    companion object {
        fun create(context: Context) = Room.databaseBuilder(context, Db::class.java, "history.db").build()
    }
}
