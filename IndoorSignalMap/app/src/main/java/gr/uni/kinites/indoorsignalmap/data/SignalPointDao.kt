package gr.uni.kinites.indoorsignalmap.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SignalPointDao {

    @Query("SELECT * FROM signal_points WHERE floorId = :floorId ORDER BY timestamp ASC, id ASC")
    fun getPointsForFloor(floorId: Int): Flow<List<SignalPointEntity>>

    @Query("SELECT * FROM signal_points ORDER BY floorId ASC, timestamp ASC, id ASC")
    suspend fun getAllPoints(): List<SignalPointEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoint(point: SignalPointEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<SignalPointEntity>)

    @Query("DELETE FROM signal_points WHERE id = :pointId")
    suspend fun deletePointById(pointId: Long)

    @Query("UPDATE signal_points SET dbm = :dbm, networkType = :networkType, timestamp = :timestamp WHERE id = :pointId")
    suspend fun updatePointReading(pointId: Long, dbm: Int, networkType: String, timestamp: Long)

    @Query("DELETE FROM signal_points WHERE id = (SELECT id FROM signal_points WHERE floorId = :floorId ORDER BY timestamp DESC, id DESC LIMIT 1)")
    suspend fun deleteLastPointForFloor(floorId: Int)

    @Query("DELETE FROM signal_points WHERE floorId = :floorId")
    suspend fun clearFloor(floorId: Int)

    @Query("DELETE FROM signal_points")
    suspend fun clearAll()
}
