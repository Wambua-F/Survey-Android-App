package com.example.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "survey_points")
data class SurveyPoint(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val name: String,
    val easting: Double,
    val northing: Double,
    val elevation: Double = 0.0,
    val description: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val utmZone: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

@Dao
interface SurveyPointDao {
    @Query("SELECT * FROM survey_points ORDER BY name ASC")
    fun getAllPoints(): Flow<List<SurveyPoint>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoint(point: SurveyPoint): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoints(points: List<SurveyPoint>): List<Long>

    @Delete
    suspend fun deletePoint(point: SurveyPoint)

    @Query("DELETE FROM survey_points WHERE id = :id")
    suspend fun deletePointById(id: Int)

    @Query("SELECT * FROM survey_points WHERE id = :id")
    suspend fun getPointById(id: Int): SurveyPoint?
}

@Database(entities = [SurveyPoint::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun surveyPointDao(): SurveyPointDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "surveyor_database"
                ).build()
                INSTANCE = instance
                instance
            }
        }
    }
}

class SurveyRepository(private val dao: SurveyPointDao) {
    val allPoints: Flow<List<SurveyPoint>> = dao.getAllPoints()

    suspend fun insert(point: SurveyPoint): Long = dao.insertPoint(point)

    suspend fun insertAll(points: List<SurveyPoint>): List<Long> = dao.insertPoints(points)

    suspend fun delete(point: SurveyPoint) = dao.deletePoint(point)

    suspend fun deleteById(id: Int) = dao.deletePointById(id)

    suspend fun getById(id: Int): SurveyPoint? = dao.getPointById(id)
}
