# Keep Room entities and generated database classes
-keep class gr.uni.kinites.indoorsignalmap.data.** { *; }
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**
