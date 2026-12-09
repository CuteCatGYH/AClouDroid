package app.acloudroid.qwq.feature.calendar.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.TimeZone

/**
 * Pure JSON parser & bidirectional CalendarContract <-> iCloud calendarws mapper
 * (100% JVM unit-testable with zero Android runtime dependencies).
 */
object CalendarEventMapper {

    /** Default iCloud blue (0xFF007AFF) used when a collection omits or sends an invalid hex color. */
    const val DEFAULT_CALENDAR_COLOR: Int = 0xFF007AFF.toInt()

    private const val URL_MARKER = "--- iCloud 链接 ---"
    private const val ATTACHMENTS_MARKER = "--- iCloud 附件 ---"

    fun parseCollectionsJson(jsonStr: String): List<RemoteCalendarCollection> {
        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("collections") ?: return emptyList()
        val out = ArrayList<RemoteCalendarCollection>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val guid = c.optString("guid", "").trim()
            if (guid.isEmpty()) continue
            out.add(
                RemoteCalendarCollection(
                    guid = guid,
                    title = c.optString("title", "").ifBlank { "iCloud" },
                    colorHex = c.optString("color", ""),
                    symbolicColor = c.optString("symbolicColor", ""),
                    ctag = c.optString("ctag", ""),
                    etag = c.optString("etag", ""),
                    order = c.optInt("order", 0),
                    isDefault = c.optBoolean("isDefault", false),
                    isFamily = c.optBoolean("isFamily", false),
                    isPrivatelyShared = c.optBoolean("isPrivatelyShared", false),
                    isPublished = c.optBoolean("isPublished", false),
                    readOnly = c.optBoolean("readOnly", false),
                    enabled = c.optBoolean("enabled", true),
                    objectType = c.optString("objectType", ""),
                    supportedType = c.optString("supportedType", "Event"),
                )
            )
        }
        return out
    }

    fun parseEventsJson(jsonStr: String): List<RemoteCalendarEvent> {
        val root = JSONObject(jsonStr)
        val arr = root.optJSONArray("events") ?: return emptyList()
        val out = ArrayList<RemoteCalendarEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val e = arr.optJSONObject(i) ?: continue
            val syncKey = e.optString("syncKey", "").trim()
            val guid = e.optString("guid", "").trim()
            val pGuid = e.optString("pGuid", "").trim()
            if (syncKey.isEmpty() || pGuid.isEmpty()) continue

            val startObj = e.optJSONObject("start") ?: continue
            val endObj = e.optJSONObject("end") ?: startObj

            out.add(
                RemoteCalendarEvent(
                    syncKey = syncKey,
                    guid = guid.ifEmpty { syncKey },
                    pGuid = pGuid,
                    etag = e.optString("etag", ""),
                    title = e.optString("title", ""),
                    location = e.optString("location", ""),
                    description = e.optString("description", ""),
                    url = e.optString("url", ""),
                    organizer = e.optString("organizer", ""),
                    allDay = e.optBoolean("allDay", false),
                    timezone = e.optString("tz", ""),
                    startDateTzOffset = e.optString("startDateTZOffset", ""),
                    durationMinutes = e.optInt("duration", 0),
                    start = parseDateParts(startObj),
                    end = parseDateParts(endObj),
                    readOnly = e.optBoolean("readOnly", false),
                    transparent = e.optBoolean("transparent", false),
                    recurrenceMaster = e.optBoolean("recurrenceMaster", false),
                    recurrenceException = e.optBoolean("recurrenceException", false),
                    rrule = e.optString("rrule", "").trim(),
                    hasAttachments = e.optBoolean("hasAttachments", false),
                    alarms = parseAlarmsArray(e.optJSONArray("alarms")),
                    invitees = parseInviteesArray(e.optJSONArray("invitees")),
                    attachments = parseAttachmentsArray(e.optJSONArray("attachments")),
                )
            )
        }
        return out
    }

    private fun parseDateParts(obj: JSONObject): CalendarDateParts = CalendarDateParts(
        year = obj.optInt("year", 1970),
        month = obj.optInt("month", 1).coerceIn(1, 12),
        day = obj.optInt("day", 1).coerceIn(1, 31),
        hour = obj.optInt("hour", 0).coerceIn(0, 23),
        minute = obj.optInt("minute", 0).coerceIn(0, 59),
    )

    private fun parseAlarmsArray(arr: JSONArray?): List<RemoteCalendarAlarm> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<RemoteCalendarAlarm>(arr.length())
        for (i in 0 until arr.length()) {
            val a = arr.optJSONObject(i) ?: continue
            out.add(
                RemoteCalendarAlarm(
                    guid = a.optString("guid", ""),
                    isLocationBased = a.optBoolean("isLocationBased", false),
                    messageType = a.optString("messageType", ""),
                    offsetMinutes = a.optInt("offsetMinutes", 0),
                    isAfterStart = a.optBoolean("isAfterStart", false),
                )
            )
        }
        return out
    }

    private fun parseInviteesArray(arr: JSONArray?): List<RemoteCalendarInvitee> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<RemoteCalendarInvitee>(arr.length())
        for (i in 0 until arr.length()) {
            val inv = arr.optJSONObject(i) ?: continue
            val email = inv.optString("email", "").trim()
            val name = inv.optString("commonName", "").trim()
            if (email.isEmpty() && name.isEmpty()) continue
            out.add(
                RemoteCalendarInvitee(
                    guid = inv.optString("guid", ""),
                    email = email,
                    commonName = name,
                    role = inv.optString("role", ""),
                    status = inv.optString("status", ""),
                    isOrganizer = inv.optBoolean("isOrganizer", false),
                    isMe = inv.optBoolean("isMe", false),
                )
            )
        }
        return out
    }

    private fun parseAttachmentsArray(arr: JSONArray?): List<RemoteCalendarAttachment> {
        if (arr == null || arr.length() == 0) return emptyList()
        val out = ArrayList<RemoteCalendarAttachment>(arr.length())
        for (i in 0 until arr.length()) {
            val att = arr.optJSONObject(i) ?: continue
            val name = att.optString("name", "").trim()
            if (name.isEmpty()) continue
            out.add(
                RemoteCalendarAttachment(
                    id = att.optString("id", ""),
                    name = name,
                    sizeBytes = att.optLong("size", 0L),
                    mimeType = att.optString("type", ""),
                    url = att.optString("url", ""),
                )
            )
        }
        return out
    }

    fun parseCalendarColor(hex: String?, fallback: Int = DEFAULT_CALENDAR_COLOR): Int {
        val raw = hex?.trim()?.removePrefix("#").orEmpty()
        if (raw.length != 6 && raw.length != 8) return fallback
        val parsed = raw.toLongOrNull(16) ?: return fallback
        return if (raw.length == 6) {
            (0xFF000000L or parsed).toInt()
        } else {
            (0xFF000000L or (parsed and 0x00FFFFFFL)).toInt()
        }
    }

    /**
     * Downlink mapper: converts a [RemoteCalendarEvent] into exact Android CalendarContract fields.
     */
    fun mapEvent(
        event: RemoteCalendarEvent,
        defaultZoneId: ZoneId = TimeZone.getDefault().toZoneId(),
    ): MappedCalendarEvent {
        val (dtStartMs, dtEndMs, tzId, rfcDuration) = if (event.allDay) {
            val startDay = safeLocalDate(event.start.year, event.start.month, event.start.day)
            val endDay = safeLocalDate(event.end.year, event.end.month, event.end.day)
            val exclusiveEndDay = if (endDay.isBefore(startDay)) startDay.plusDays(1) else endDay.plusDays(1)
            val days = ChronoUnit.DAYS.between(startDay, exclusiveEndDay).coerceAtLeast(1L)
            val startMs = startDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            val endMs = exclusiveEndDay.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            Quad(startMs, endMs, "UTC", "P${days}D")
        } else {
            val zone = resolveZoneId(event.timezone, event.startDateTzOffset, defaultZoneId)
            val startLdt = safeLocalDateTime(event.start)
            val endLdt = safeLocalDateTime(event.end)
            val startMs = startLdt.atZone(zone).toInstant().toEpochMilli()
            val rawEndMs = endLdt.atZone(zone).toInstant().toEpochMilli()
            val endMs = when {
                rawEndMs > startMs -> rawEndMs
                event.durationMinutes > 0 -> startMs + event.durationMinutes * 60_000L
                else -> startMs
            }
            val durSec = ((endMs - startMs) / 1000L).coerceAtLeast(0L)
            Quad(startMs, endMs, zone.id, "PT${durSec}S")
        }

        val combinedDescription = mergeDescriptionUrlAndAttachments(
            description = event.description,
            url = event.url,
            attachments = event.attachments,
        )
        val reminderMinutes = event.alarms
            .asSequence()
            .filter { !it.isLocationBased && !it.isAfterStart && it.offsetMinutes >= 0 }
            .map { it.offsetMinutes }
            .distinct()
            .sorted()
            .toList()

        val cleanRRule = event.rrule.trim().takeIf { it.isNotEmpty() }

        return MappedCalendarEvent(
            syncKey = event.syncKey,
            guid = event.guid,
            collectionGuid = event.pGuid,
            etag = event.etag,
            title = event.title,
            location = event.location.trim().takeIf { it.isNotEmpty() },
            description = combinedDescription,
            organizer = event.organizer.trim().takeIf { it.isNotEmpty() },
            allDay = event.allDay,
            dtStartMs = dtStartMs,
            dtEndMs = dtEndMs,
            rfcDuration = if (cleanRRule != null) rfcDuration else null,
            rrule = cleanRRule,
            eventTimezone = tzId,
            availabilityFree = event.transparent,
            reminderMinutes = reminderMinutes,
            invitees = event.invitees,
        )
    }

    /**
     * Uplink mapper: converts a locally created/edited Android [LocalDirtyEvent] into the JSON
     * payload expected by Go's `Icloudcore.upsertCalendarEvent(requestJSON)`.
     */
    fun buildUpsertRequestJson(
        dirty: LocalDirtyEvent,
        defaultZoneId: ZoneId = TimeZone.getDefault().toZoneId(),
        lang: String = "zh-cn",
    ): String {
        val cleanDesc = stripReadOnlySyntheticBlocks(dirty.description)
        val effectiveEndMs = resolveEffectiveEndMs(dirty)

        val (startParts, endParts, tzId, durationMinutes) = if (dirty.allDay) {
            val startDay = Instant.ofEpochMilli(dirty.dtStartMs).atZone(ZoneOffset.UTC).toLocalDate()
            val exclusiveEndDay = Instant.ofEpochMilli(effectiveEndMs).atZone(ZoneOffset.UTC).toLocalDate()
            // Convert Android exclusive [startDay, exclusiveEndDay) back to iCloud inclusive [startDay, endDay].
            val inclusiveEndDay = if (exclusiveEndDay.isAfter(startDay)) {
                exclusiveEndDay.minusDays(1)
            } else {
                startDay
            }
            val diffDays = ChronoUnit.DAYS.between(startDay, inclusiveEndDay).coerceAtLeast(0L).toInt()
            Quad(
                CalendarDateParts(startDay.year, startDay.monthValue, startDay.dayOfMonth, 0, 0),
                CalendarDateParts(inclusiveEndDay.year, inclusiveEndDay.monthValue, inclusiveEndDay.dayOfMonth, 0, 0),
                defaultZoneId.id,
                diffDays * 1440,
            )
        } else {
            val zone = resolveZoneId(dirty.eventTimezone, "", defaultZoneId)
            val startZdt = Instant.ofEpochMilli(dirty.dtStartMs).atZone(zone)
            val endZdt = Instant.ofEpochMilli(effectiveEndMs).atZone(zone)
            val durMins = ((effectiveEndMs - dirty.dtStartMs) / 60_000L).coerceAtLeast(0L).toInt()
            Quad(
                CalendarDateParts(startZdt.year, startZdt.monthValue, startZdt.dayOfMonth, startZdt.hour, startZdt.minute),
                CalendarDateParts(endZdt.year, endZdt.monthValue, endZdt.dayOfMonth, endZdt.hour, endZdt.minute),
                zone.id,
                durMins,
            )
        }

        return JSONObject().apply {
            put("pGuid", dirty.collectionGuid)
            if (dirty.guid.isNotBlank()) put("guid", dirty.guid)
            if (dirty.etag.isNotBlank()) put("etag", dirty.etag)
            put("title", dirty.title)
            put("location", dirty.location)
            put("description", cleanDesc)
            put("allDay", dirty.allDay)
            put("tz", tzId)
            put("start", datePartsToJson(startParts))
            put("end", datePartsToJson(endParts))
            put("duration", durationMinutes)
            put("transparent", dirty.availabilityFree)
            if (dirty.rrule.isNotBlank()) put("rrule", dirty.rrule.trim())
            put("usertz", defaultZoneId.id)
            put("lang", lang)
            val remArr = JSONArray()
            dirty.reminderMinutes.distinct().sorted().forEach { remArr.put(it) }
            put("reminderMinutes", remArr)
        }.toString()
    }

    private fun datePartsToJson(p: CalendarDateParts): JSONObject = JSONObject().apply {
        put("year", p.year)
        put("month", p.month)
        put("day", p.day)
        put("hour", p.hour)
        put("minute", p.minute)
    }

    /**
     * Resolves an event's end timestamp from `DTEND` or RFC 5545 `DURATION` (used by recurring events).
     */
    fun resolveEffectiveEndMs(dirty: LocalDirtyEvent): Long {
        if (dirty.dtEndMs > dirty.dtStartMs) return dirty.dtEndMs
        val parsedDurMs = parseRfcDurationMillis(dirty.rfcDuration)
        if (parsedDurMs > 0L) return dirty.dtStartMs + parsedDurMs
        return if (dirty.allDay) dirty.dtStartMs + 86_400_000L else dirty.dtStartMs
    }

    /**
     * Parses RFC 5545 duration strings such as `P1D`, `P3D`, `PT3600S`, `PT1H30M`, `P1W`.
     */
    fun parseRfcDurationMillis(raw: String?): Long {
        val s = raw?.trim()?.uppercase(Locale.US).orEmpty()
        if (s.isEmpty() || !s.startsWith("P")) return 0L
        val match = Regex("""^P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$""").matchEntire(s)
            ?: return 0L
        val weeks = match.groupValues[1].toLongOrNull() ?: 0L
        val days = match.groupValues[2].toLongOrNull() ?: 0L
        val hours = match.groupValues[3].toLongOrNull() ?: 0L
        val mins = match.groupValues[4].toLongOrNull() ?: 0L
        val secs = match.groupValues[5].toLongOrNull() ?: 0L
        val totalSecs = weeks * 7 * 86400 + days * 86400 + hours * 3600 + mins * 60 + secs
        return totalSecs * 1000L
    }

    fun resolveZoneId(tzName: String, offsetStr: String, fallback: ZoneId): ZoneId {
        val cleanTz = tzName.trim()
        if (cleanTz.isNotEmpty()) {
            runCatching { return ZoneId.of(cleanTz) }
        }
        val cleanOffset = offsetStr.trim()
        if (cleanOffset.isNotEmpty()) {
            val normalized = if (cleanOffset.startsWith("+") || cleanOffset.startsWith("-")) {
                cleanOffset
            } else {
                "+$cleanOffset"
            }
            runCatching { return ZoneOffset.of(normalized) }
        }
        return fallback
    }

    fun mergeDescriptionUrlAndAttachments(
        description: String,
        url: String,
        attachments: List<RemoteCalendarAttachment> = emptyList(),
    ): String? {
        val parts = mutableListOf<String>()
        val cleanDesc = description.trim()
        val cleanUrl = url.trim()
        if (cleanDesc.isNotEmpty()) parts.add(cleanDesc)
        if (cleanUrl.isNotEmpty() && !cleanDesc.contains(cleanUrl)) {
            parts.add("$URL_MARKER\n$cleanUrl")
        }
        if (attachments.isNotEmpty()) {
            val attLines = attachments.joinToString("\n") { att ->
                val sizeSuffix = formatAttachmentSize(att.sizeBytes)
                if (sizeSuffix.isNotEmpty()) "📎 ${att.name} ($sizeSuffix)" else "📎 ${att.name}"
            }
            parts.add("$ATTACHMENTS_MARKER\n$attLines")
        }
        return parts.joinToString("\n\n").takeIf { it.isNotEmpty() }
    }

    /**
     * Strips the synthetic URL / attachment summary blocks appended on downlink so uplink edits
     * never pollute or duplicate URL/attachment text inside iCloud's `description` field.
     */
    fun stripReadOnlySyntheticBlocks(description: String): String {
        val urlIdx = description.indexOf(URL_MARKER)
        val attIdx = description.indexOf(ATTACHMENTS_MARKER)
        val cut = listOf(urlIdx, attIdx).filter { it >= 0 }.minOrNull() ?: return description.trim()
        return description.substring(0, cut).trim()
    }

    private fun formatAttachmentSize(bytes: Long): String = when {
        bytes <= 0L -> ""
        bytes < 1024L -> "${bytes} B"
        bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    }

    fun computeSyncWindow(
        today: LocalDate,
        pastMonths: Int,
        futureMonths: Int,
    ): Pair<String, String> {
        val start = today.minusMonths(pastMonths.coerceAtLeast(1).toLong()).withDayOfMonth(1)
        val end = today.plusMonths(futureMonths.coerceAtLeast(1).toLong())
        return start.toString() to end.toString()
    }

    private fun safeLocalDate(year: Int, month: Int, day: Int): LocalDate {
        val clampedMonth = month.coerceIn(1, 12)
        val base = LocalDate.of(year.coerceIn(1970, 2100), clampedMonth, 1)
        val clampedDay = day.coerceIn(1, base.lengthOfMonth())
        return base.withDayOfMonth(clampedDay)
    }

    private fun safeLocalDateTime(parts: CalendarDateParts): LocalDateTime {
        val d = safeLocalDate(parts.year, parts.month, parts.day)
        return d.atTime(parts.hour.coerceIn(0, 23), parts.minute.coerceIn(0, 59))
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
}
