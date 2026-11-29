package com.blyzard.track

import java.time.Instant
import java.util.Locale

/** Writes a track as GPX 1.1, the format other mapping tools read. */
object GpxWriter {
    fun write(name: String, points: List<TrackPoint>): String {
        val sb = StringBuilder()
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<gpx version=\"1.1\" creator=\"Track\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        sb.append("  <trk>\n")
        sb.append("    <name>").append(escape(name)).append("</name>\n")
        sb.append("    <trkseg>\n")
        for (p in points) {
            sb.append("      <trkpt lat=\"").append(coord(p.lat))
                .append("\" lon=\"").append(coord(p.lon)).append("\">")
            if (p.altitude != null) {
                sb.append("<ele>").append(String.format(Locale.ROOT, "%.1f", p.altitude)).append("</ele>")
            }
            sb.append("<time>").append(Instant.ofEpochMilli(p.time).toString()).append("</time>")
            sb.append("</trkpt>\n")
        }
        sb.append("    </trkseg>\n")
        sb.append("  </trk>\n")
        sb.append("</gpx>\n")
        return sb.toString()
    }

    private fun coord(v: Double) = String.format(Locale.ROOT, "%.7f", v)

    private fun escape(s: String) = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
