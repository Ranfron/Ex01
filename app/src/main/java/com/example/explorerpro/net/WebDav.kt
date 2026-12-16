// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 ExplorerPro contributors

package com.example.explorerpro.net

import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * The parts of WebDAV (RFC 4918) that need no files or sockets: the XML that answers a PROPFIND, dates, the Depth and
 * Destination headers. A PC or Mac can then mount the phone as a network drive. [HttpFileServer] does the rest.
 */
object WebDav {

    /** What PROPFIND tells about one file or folder. [href] is already URL-encoded; a folder's ends with "/". */
    class Resource(
        val href: String,
        val name: String,
        val dir: Boolean,
        val size: Long,
        val modified: Long,
        val mime: String
    )

    const val ALLOW_READ = "OPTIONS, GET, HEAD, PROPFIND"
    const val ALLOW_WRITE = "OPTIONS, GET, HEAD, PROPFIND, PROPPATCH, PUT, MKCOL, DELETE, MOVE, COPY, LOCK, UNLOCK"

    val readMethods = setOf("OPTIONS", "PROPFIND")
    val writeMethods = setOf("PUT", "MKCOL", "DELETE", "MOVE", "COPY", "PROPPATCH", "LOCK", "UNLOCK")

    fun isDavMethod(method: String): Boolean = method in readMethods || method in writeMethods

    /** RFC 1123 in GMT, the date format WebDAV and HTTP use ("Tue, 15 Nov 1994 08:12:31 GMT"). */
    fun httpDate(millis: Long): String {
        val f = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("GMT")
        return f.format(Date(millis))
    }

    /** ISO 8601 in UTC, for `creationdate`. */
    fun isoDate(millis: Long): String {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.format(Date(millis))
    }

    /** 0 for "0", otherwise 1. "infinity" (and a missing header) would walk the whole phone, so it is answered as 1. */
    fun depth(header: String?): Int = if (header?.trim() == "0") 0 else 1

    fun escape(text: String): String =
        text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    /** The 207 answer to a PROPFIND: one `response` per resource. */
    fun multistatus(items: List<Resource>): String {
        val sb = StringBuilder("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\">\n")
        for (r in items) {
            sb.append("<D:response><D:href>").append(escape(r.href)).append("</D:href><D:propstat><D:prop>")
            sb.append("<D:displayname>").append(escape(r.name)).append("</D:displayname>")
            sb.append("<D:creationdate>").append(isoDate(r.modified)).append("</D:creationdate>")
            sb.append("<D:getlastmodified>").append(httpDate(r.modified)).append("</D:getlastmodified>")
            if (r.dir) {
                sb.append("<D:resourcetype><D:collection/></D:resourcetype>")
            } else {
                sb.append("<D:resourcetype/>")
                sb.append("<D:getcontentlength>").append(r.size).append("</D:getcontentlength>")
                sb.append("<D:getcontenttype>").append(escape(r.mime)).append("</D:getcontenttype>")
            }
            sb.append("</D:prop><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response>\n")
        }
        return sb.append("</D:multistatus>\n").toString()
    }

    /** A PROPPATCH is accepted without changing anything (a phone's files keep the times they have); clients only want a 207. */
    fun propPatchAnswer(href: String): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:multistatus xmlns:D=\"DAV:\"><D:response><D:href>" +
            escape(href) + "</D:href><D:propstat><D:prop/><D:status>HTTP/1.1 200 OK</D:status></D:propstat></D:response></D:multistatus>\n"

    /** The answer to LOCK. Locks are not enforced (one person, one phone); some clients refuse to write without one. */
    fun lockAnswer(token: String, owner: String = ""): String =
        "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n<D:prop xmlns:D=\"DAV:\"><D:lockdiscovery><D:activelock>" +
            "<D:locktype><D:write/></D:locktype><D:lockscope><D:exclusive/></D:lockscope><D:depth>infinity</D:depth>" +
            (if (owner.isEmpty()) "" else "<D:owner>" + escape(owner) + "</D:owner>") +
            "<D:timeout>Second-3600</D:timeout><D:locktoken><D:href>" + escape(token) + "</D:href></D:locktoken>" +
            "</D:activelock></D:lockdiscovery></D:prop>\n"

    /**
     * The decoded path in a `Destination` header, which may be a full URL ("http://phone:8080/a%20b/c") or just a path.
     * Null when it is missing or cannot be read.
     */
    fun destinationPath(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val raw = try {
            val uri = URI(header.trim())
            uri.rawPath ?: return null
        } catch (e: Exception) {
            return null
        }
        return try {
            URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        } catch (e: Exception) {
            null
        }
    }
}
