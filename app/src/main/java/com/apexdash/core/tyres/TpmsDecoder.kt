package com.apexdash.core.tyres

/** Kilopascals in a psi, and in a bar. Pressures are kept in kPa above the air outside (gauge pressure). */
const val KPA_PER_PSI = 6.894757
const val KPA_PER_BAR = 100.0

/**
 * The two kinds of Bluetooth valve-cap sensor Apex can read, named after the phone app each one comes
 * with (the listing for a kit says which). Both shout their readings to anything listening, so nothing
 * pairs with them and their own app can still be used alongside Apex.
 */
enum class TpmsFormat(val app: String) {
    /**
     * Sold under VSTM, Visture, ZEEPIN, TP630, WISTEK and many unbranded names. Names itself
     * "TPMS1_10BFD2" (the number is the sensor's, the rest the end of its address). Pressure to a
     * pascal, temperature to a hundredth of a degree, battery in %, and a flag for a fast leak.
     * Wakes when its pressure changes, sends for about half a minute, and sleeps again.
     */
    TPMSII("TPMSII"),

    /**
     * PECHAM and others, named "BR". Pressure to a tenth of a psi, whole degrees, battery in volts.
     * Sends every 10 to 30 seconds while the wheel turns, every few minutes when it doesn't.
     */
    SYTPMS("SYTPMS"),
}

/** One broadcast from a tyre sensor. [id] is its Bluetooth address, the same every time. */
data class TpmsReading(
    val id: String,
    val format: TpmsFormat,
    /** Gauge pressure, kPa: what a tyre gauge would read. */
    val kpa: Double,
    /** At the valve, for a cap sensor: between the air in the tyre and the air outside it. */
    val celsius: Double?,
    val batteryPct: Int? = null,
    val batteryVolts: Double? = null,
    /** The sensor itself says the pressure is dropping fast. */
    val alarm: Boolean = false,
    /** The number printed on the sensor or in its name (1 to 4), if it has one. */
    val number: Int? = null,
) {
    /** The end of its address, as some apps show it: "10BFD2". */
    val tag: String get() = id.filter { it.isLetterOrDigit() }.takeLast(6).uppercase()

    val batteryLow: Boolean
        get() = (batteryPct != null && batteryPct < LOW_BATTERY_PCT) || (batteryVolts != null && batteryVolts < LOW_BATTERY_V)

    companion object {
        const val LOW_BATTERY_PCT = 20
        const val LOW_BATTERY_V = 2.5
    }
}

/**
 * Reads tyre sensors' Bluetooth adverts, as Android hands them over: the manufacturer data split into
 * its 16-bit company number and the bytes after it, and the 16-bit service numbers advertised. Plain
 * Kotlin, so every byte can be tested. The layouts are the ones worked out and tested on real sensors
 * by the open-source bkbilly/tpms_ble and julianjc84/TPMS projects.
 */
object TpmsDecoder {
    /** TPMSII sensors put their readings under this company number. */
    const val TPMSII_COMPANY = 0x0100

    /** SYTPMS ("BR") sensors advertise this service. */
    const val SYTPMS_SERVICE = 0x27A5

    /** The service as Android writes a 16-bit number in full. */
    const val SYTPMS_SERVICE_UUID = "000027a5-0000-1000-8000-00805f9b34fb"

    /** SYTPMS pressure is absolute, in tenths of a psi: this much is the air outside. */
    private const val SYTPMS_ATMOSPHERE_TENTHS = 145

    private val NUMBERED = Regex("""^TPMS([1-9])_""", RegexOption.IGNORE_CASE)

    /** A reading, or null if the advert isn't from a sensor Apex knows or doesn't make sense. */
    fun decode(address: String, name: String?, services: Set<Int>, manufacturer: Map<Int, ByteArray>): TpmsReading? {
        manufacturer[TPMSII_COMPANY]?.let { data -> tpmsii(address, name, data)?.let { return it } }
        if (SYTPMS_SERVICE in services || name == "BR") {
            for ((company, data) in manufacturer) sytpms(address, company, data)?.let { return it }
        }
        return null
    }

    /**
     * 16 bytes: the sensor's address (6), pressure in pascals (4, little-endian), temperature in
     * hundredths of a degree (4, little-endian, signed), battery % (1), and 1 when it's losing air fast.
     */
    fun tpmsii(address: String, name: String?, data: ByteArray): TpmsReading? {
        if (data.size != 16) return null
        val pa = int32le(data, 6)
        val hundredths = int32le(data, 10)
        val kpa = pa / 1000.0
        val celsius = hundredths / 100.0
        if (!saneKpa(kpa) || celsius !in MIN_C..MAX_C) return null
        val pct = data[14].toInt() and 0xFF
        return TpmsReading(
            id = address.uppercase(),
            format = TpmsFormat.TPMSII,
            kpa = kpa,
            celsius = celsius,
            batteryPct = pct.takeIf { it <= 100 },
            alarm = data[15].toInt() and 0xFF == 1,
            number = name?.let { NUMBERED.find(it)?.groupValues?.get(1)?.toInt() },
        )
    }

    /**
     * Seven bytes on the air: status, battery in tenths of a volt, temperature in degrees (signed),
     * absolute pressure in tenths of a psi (2, big-endian), and two check bytes. Android reads the
     * first two as a company number ([company], little-endian), leaving five in [data].
     */
    fun sytpms(address: String, company: Int, data: ByteArray): TpmsReading? {
        if (data.size != 5) return null
        val volts = ((company ushr 8) and 0xFF) / 10.0
        val celsius = data[0].toDouble()
        val tenths = ((data[1].toInt() and 0xFF) shl 8) or (data[2].toInt() and 0xFF)
        val kpa = (tenths - SYTPMS_ATMOSPHERE_TENTHS) / 10.0 * KPA_PER_PSI
        if (!saneKpa(kpa) || celsius !in MIN_C..MAX_C) return null
        return TpmsReading(
            id = address.uppercase(),
            format = TpmsFormat.SYTPMS,
            kpa = kpa,
            celsius = celsius,
            batteryVolts = volts.takeIf { it in 1.5..3.7 },
        )
    }

    private fun int32le(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8) or ((b[at + 2].toInt() and 0xFF) shl 16) or (b[at + 3].toInt() shl 24)

    /** A sensor off its valve reads a little under nothing; nothing on a car runs at 145 psi. */
    private fun saneKpa(kpa: Double) = kpa in -30.0..1000.0

    private const val MIN_C = -40.0
    private const val MAX_C = 125.0
}
