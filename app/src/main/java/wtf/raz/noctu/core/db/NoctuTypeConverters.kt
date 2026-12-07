package wtf.raz.noctu.core.db

import androidx.room.TypeConverter

class NoctuTypeConverters {
    @TypeConverter
    fun fromSourceType(value: BookSourceType): String = value.name

    @TypeConverter
    fun toSourceType(raw: String): BookSourceType = BookSourceType.valueOf(raw)

    @TypeConverter
    fun fromBookStatus(value: BookStatus): String = value.name

    @TypeConverter
    fun toBookStatus(raw: String): BookStatus = BookStatus.valueOf(raw)
}
