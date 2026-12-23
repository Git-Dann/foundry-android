package uk.co.gitwork.foundry.samples

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The invented business every sample shares, so a client or a person is the same everywhere they appear. */
object World {
    class Person(val id: String, val name: String, val role: String)
    class Client(val id: String, val slug: String, val name: String, val colour: String, val logo: String?, val team: List<Person>)

    val me = Person("me", "Dana Rowe", "ADMIN")
    val priya = Person("u-priya", "Priya Shah", "STAFF")
    val amara = Person("u-amara", "Amara Okafor", "DEVELOPER")
    val tom = Person("u-tom", "Tom Ellery", "DEVELOPER")
    val ines = Person("u-ines", "In\u00EAs Duarte", "DEVELOPER")
    val kofi = Person("u-kofi", "Kofi Mensah", "DEVELOPER")
    val people = listOf(me, priya, amara, tom, ines, kofi)

    val clients by lazy {
        listOf(
            Client("c-harbour", "harbour-health", "Harbour Health", "#0F766E", logo("#0F766E", "#FFFFFF", Mark.WAVE), listOf(priya, amara, tom)),
            Client("c-northwind", "northwind-outdoors", "Northwind Outdoors", "#B45309", logo("#FFFFFF", "#B45309", Mark.PEAK), listOf(priya, ines)),
            Client("c-juniper", "juniper-studio", "Juniper Studio", "#7C3AED", logo("#1E1033", "#C4B5FD", Mark.RINGS), listOf(kofi)),
            Client("c-tidewater", "tidewater", "Tidewater", "#1D4ED8", logo("#FFFFFF", "#1D4ED8", Mark.WAVE), listOf(priya, tom, kofi, ines)),
            Client("c-orchard", "orchard-lane", "Orchard Lane", "#BE123C", null, listOf(amara)),
            Client("c-beacon", "beacon-energy", "Beacon Energy", "#CA8A04", logo("#FACC15", "#1C1917", Mark.PEAK), listOf(tom, ines)),
        )
    }

    fun client(slug: String) = clients.firstOrNull { it.slug == slug }

    /** A moment this many hours ago (or, negative, from now), as the server writes one. */
    fun ago(hours: Double): String = Instant.now().minusSeconds((hours * 3600).toLong()).truncatedTo(ChronoUnit.SECONDS).toString()
    /** A day this many days from today. */
    fun day(offset: Long): String = LocalDate.now().plusDays(offset).toString()
    fun dayAt(offset: Long): String = day(offset) + "T00:00:00.000Z"

    fun string(text: String?): String = if (text == null) "null" else "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private enum class Mark { WAVE, PEAK, RINGS }

    /** Logos the way clients send them: some fill their square, some sit on white with a margin. */
    private fun logo(back: String, ink: String, mark: Mark): String {
        val side = 256
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap).apply { drawColor(Color.parseColor(back)) }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor(ink); strokeWidth = 22f; strokeCap = Paint.Cap.ROUND }
        when (mark) {
            Mark.PEAK -> canvas.drawPath(Path().apply { moveTo(48f, 190f); lineTo(118f, 70f); lineTo(150f, 126f); lineTo(168f, 100f); lineTo(212f, 190f); close() }, paint)
            Mark.WAVE -> {
                paint.style = Paint.Style.STROKE
                for (y in listOf(92f, 132f, 172f)) canvas.drawPath(Path().apply { moveTo(56f, y); cubicTo(96f, y - 44f, 128f, y + 44f, 200f, y - 8f) }, paint)
            }
            Mark.RINGS -> {
                paint.style = Paint.Style.STROKE
                canvas.drawOval(RectF(56f, 80f, 152f, 176f), paint)
                canvas.drawOval(RectF(104f, 80f, 200f, 176f), paint)
            }
        }
        val png = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        return "data:image/png;base64," + Base64.encodeToString(png, Base64.NO_WRAP)
    }
}
