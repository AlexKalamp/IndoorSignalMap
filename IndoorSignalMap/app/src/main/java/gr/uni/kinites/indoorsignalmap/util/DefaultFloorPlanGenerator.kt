package gr.uni.kinites.indoorsignalmap.util

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface

/**
 * Generates built-in architectural floor-plan bitmaps for the 3 default building floors.
 * Reusable Paint instances are cached once and generation is thread-safe so it can run off the UI thread.
 */
object DefaultFloorPlanGenerator {

    private const val WIDTH = 1200
    private const val HEIGHT = 900

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        strokeWidth = 1.5f
        style = Paint.Style.STROKE
    }
    private val outerWallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        strokeWidth = 12f
        style = Paint.Style.STROKE
    }
    private val innerWallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 7f
        style = Paint.Style.STROKE
    }
    private val roomFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FFFFFF")
        style = Paint.Style.FILL
    }
    private val corridorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F1F5F9")
        style = Paint.Style.FILL
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        textSize = 30f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val roomLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        textSize = 24f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }
    private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 18f
        textAlign = Paint.Align.CENTER
    }
    private val stairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        strokeWidth = 3f
        style = Paint.Style.STROKE
    }
    private val doorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#F8FAFC")
        strokeWidth = 10f
        style = Paint.Style.STROKE
    }
    private val doorArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        strokeWidth = 2.5f
        style = Paint.Style.STROKE
        pathEffect = DashPathEffect(floatArrayOf(8f, 6f), 0f)
    }
    private val northPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        textSize = 24f
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
    }

    @Synchronized
    fun createFloorPlanBitmap(floorId: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.drawColor(Color.parseColor("#F8FAFC"))

        val step = 60
        for (x in 0..WIDTH step step) {
            canvas.drawLine(x.toFloat(), 0f, x.toFloat(), HEIGHT.toFloat(), gridPaint)
        }
        for (y in 0..HEIGHT step step) {
            canvas.drawLine(0f, y.toFloat(), WIDTH.toFloat(), y.toFloat(), gridPaint)
        }

        val outerRect = RectF(60f, 80f, WIDTH - 60f, HEIGHT - 60f)
        canvas.drawRect(outerRect, roomFillPaint)

        when (floorId) {
            0 -> drawGroundFloor(canvas, outerRect)
            1 -> drawFirstFloor(canvas, outerRect)
            else -> drawSecondFloor(canvas, outerRect)
        }

        canvas.drawRect(outerRect, outerWallPaint)

        val floorTitle = when (floorId) {
            0 -> "ΚΑΤΟΨΗ ΙΣΟΓΕΙΟΥ (GROUND FLOOR - 0)"
            1 -> "ΚΑΤΟΨΗ 1ου ΟΡΟΦΟΥ (FIRST FLOOR - 1)"
            else -> "ΚΑΤΟΨΗ 2ου ΟΡΟΦΟΥ (SECOND FLOOR - 2)"
        }
        canvas.drawText(floorTitle, 60f, 52f, titlePaint)
        canvas.drawText("N ▲  Κλίμακα 1:100", WIDTH - 60f, 52f, northPaint)

        return bitmap
    }

    private fun drawGroundFloor(canvas: Canvas, outer: RectF) {
        val corridor = RectF(outer.left, 390f, outer.right, 540f)
        canvas.drawRect(corridor, corridorFillPaint)

        canvas.drawLine(outer.left, 390f, outer.right, 390f, innerWallPaint)
        canvas.drawLine(560f, outer.top, 560f, 390f, innerWallPaint)
        canvas.drawLine(880f, outer.top, 880f, 390f, innerWallPaint)

        canvas.drawLine(outer.left, 540f, outer.right, 540f, innerWallPaint)
        canvas.drawLine(480f, 540f, 480f, outer.bottom, innerWallPaint)
        canvas.drawLine(860f, 540f, 860f, outer.bottom, innerWallPaint)

        drawStairs(canvas, RectF(910f, 110f, 1110f, 240f))

        drawDoorHorizontal(canvas, 280f, 390f, 70f, true)
        drawDoorHorizontal(canvas, 700f, 390f, 65f, true)
        drawDoorHorizontal(canvas, 250f, 540f, 70f, false)
        drawDoorHorizontal(canvas, 650f, 540f, 70f, false)
        drawDoorHorizontal(canvas, 980f, 540f, 65f, false)

        drawRoomText(canvas, "ΑΜΦΙΘΕΑΤΡΟ Α", "Ισχυρό 5G/4G κοντά στα παράθυρα", 310f, 230f)
        drawRoomText(canvas, "ΓΡΑΜΜΑΤΕΙΑ", "Γραφείο Υποδοχής", 720f, 230f)
        drawRoomText(canvas, "ΚΛΙΜΑΚΟΣΤΑΣΙΟ", "Ανελκυστήρας & Σκάλες", 1010f, 310f)
        drawRoomText(canvas, "ΚΕΝΤΡΙΚΟΣ ΔΙΑΔΡΟΜΟΣ ΙΣΟΓΕΙΟΥ", "Κύρια Είσοδος Κτιρίου ◀", 600f, 470f)
        drawRoomText(canvas, "ΕΡΓΑΣΤΗΡΙΟ ΚΙΝΗΤΩΝ", "Πάγκοι Δοκιμών", 270f, 690f)
        drawRoomText(canvas, "ΑΙΘΟΥΣΑ ΑΝΑΜΟΝΗΣ", "Χώρος Φοιτητών", 670f, 690f)
        drawRoomText(canvas, "SERVER ROOM", "Χαμηλό Σήμα (Θωράκιση)", 1000f, 690f)
    }

    private fun drawFirstFloor(canvas: Canvas, outer: RectF) {
        val corridor = RectF(outer.left, 400f, outer.right, 530f)
        canvas.drawRect(corridor, corridorFillPaint)

        canvas.drawLine(outer.left, 400f, outer.right, 400f, innerWallPaint)
        canvas.drawLine(360f, outer.top, 360f, 400f, innerWallPaint)
        canvas.drawLine(640f, outer.top, 640f, 400f, innerWallPaint)
        canvas.drawLine(900f, outer.top, 900f, 400f, innerWallPaint)

        canvas.drawLine(outer.left, 530f, outer.right, 530f, innerWallPaint)
        canvas.drawLine(540f, 530f, 540f, outer.bottom, innerWallPaint)
        canvas.drawLine(880f, 530f, 880f, outer.bottom, innerWallPaint)

        drawStairs(canvas, RectF(920f, 110f, 1110f, 240f))

        drawDoorHorizontal(canvas, 190f, 400f, 65f, true)
        drawDoorHorizontal(canvas, 480f, 400f, 65f, true)
        drawDoorHorizontal(canvas, 750f, 400f, 65f, true)
        drawDoorHorizontal(canvas, 280f, 530f, 70f, false)
        drawDoorHorizontal(canvas, 700f, 530f, 65f, false)
        drawDoorHorizontal(canvas, 980f, 530f, 60f, false)

        drawRoomText(canvas, "ΑΙΘΟΥΣΑ 101", "Διδασκαλία", 210f, 240f)
        drawRoomText(canvas, "ΑΙΘΟΥΣΑ 102", "Διδασκαλία", 500f, 240f)
        drawRoomText(canvas, "ΑΙΘΟΥΣΑ 103", "Σεμινάρια", 770f, 240f)
        drawRoomText(canvas, "ΚΛΙΜΑΚΟΣΤΑΣΙΟ", "1ος Όροφος", 1020f, 320f)
        drawRoomText(canvas, "ΔΙΑΔΡΟΜΟΣ 1ου ΟΡΟΦΟΥ", "Εσωτερικός Διάδρομος", 600f, 470f)
        drawRoomText(canvas, "ΕΡΓ. ΤΗΛΕΠΙΚΟΙΝΩΝΙΩΝ", "Μετρήσεις RF & Κεραίες", 300f, 690f)
        drawRoomText(canvas, "ΓΡΑΦΕΙΑ ΚΑΘΗΓΗΤΩΝ", "Πτέρυγα Α", 710f, 690f)
        drawRoomText(canvas, "WC / Η/Μ", "Εσωτερικός Χώρος", 1010f, 690f)
    }

    private fun drawSecondFloor(canvas: Canvas, outer: RectF) {
        val corridor = RectF(outer.left, 390f, 900f, 530f)
        canvas.drawRect(corridor, corridorFillPaint)

        canvas.drawLine(outer.left, 390f, 900f, 390f, innerWallPaint)
        canvas.drawLine(620f, outer.top, 620f, 390f, innerWallPaint)
        canvas.drawLine(900f, outer.top, 900f, outer.bottom, innerWallPaint)

        canvas.drawLine(outer.left, 530f, 900f, 530f, innerWallPaint)
        canvas.drawLine(450f, 530f, 450f, outer.bottom, innerWallPaint)

        drawStairs(canvas, RectF(930f, 110f, 1110f, 240f))

        drawDoorHorizontal(canvas, 320f, 390f, 75f, true)
        drawDoorHorizontal(canvas, 740f, 390f, 65f, true)
        drawDoorHorizontal(canvas, 230f, 530f, 70f, false)
        drawDoorHorizontal(canvas, 660f, 530f, 70f, false)

        drawRoomText(canvas, "ΚΕΝΤΡΙΚΗ ΒΙΒΛΙΟΘΗΚΗ", "Αναγνωστήριο 2ου Ορόφου", 340f, 230f)
        drawRoomText(canvas, "ΑΙΘΟΥΣΑ Η/Υ", "Νησίδα Υπολογιστών", 760f, 230f)
        drawRoomText(canvas, "ΔΙΑΔΡΟΜΟΣ 2ου ΟΡΟΦΟΥ", "Πρόσβαση Βιβλιοθήκης", 480f, 465f)
        drawRoomText(canvas, "ΑΙΘΟΥΣΑ ΣΥΝΕΔΡΙΑΣΕΩΝ", "Meeting Room", 255f, 690f)
        drawRoomText(canvas, "ΕΡΕΥΝΗΤΙΚΟ ΕΡΓ. 5G", "Κεραίες & Small Cells", 675f, 690f)
        drawRoomText(canvas, "ΚΛΙΜΑΚΟΣΤΑΣΙΟ", "& Αίθριο Ορόφου", 1020f, 530f)
    }

    private fun drawStairs(canvas: Canvas, rect: RectF) {
        canvas.drawRect(rect, stairPaint)
        val steps = 8
        val stepW = rect.width() / steps
        for (i in 1 until steps) {
            val x = rect.left + i * stepW
            canvas.drawLine(x, rect.top, x, rect.bottom, stairPaint)
        }
        canvas.drawLine(rect.left + 15f, rect.centerY(), rect.right - 15f, rect.centerY(), stairPaint)
    }

    private fun drawDoorHorizontal(
        canvas: Canvas,
        startX: Float,
        wallY: Float,
        width: Float,
        opensUp: Boolean
    ) {
        canvas.drawLine(startX, wallY, startX + width, wallY, doorPaint)
        // Hinge sits at (startX, wallY) with radius = door width.
        val arcRect = RectF(startX - width, wallY - width, startX + width, wallY + width)
        val startAngle = if (opensUp) 270f else 0f
        canvas.drawArc(arcRect, startAngle, 90f, true, doorArcPaint)
    }

    private fun drawRoomText(
        canvas: Canvas,
        title: String,
        subtitle: String,
        cx: Float,
        cy: Float
    ) {
        canvas.drawText(title, cx, cy, roomLabelPaint)
        canvas.drawText(subtitle, cx, cy + 28f, subLabelPaint)
    }
}
