/* This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 *
 * Copyright (c) 2026 Edgars Grinvalds <edgars.grinvalds@brain.lv>
 */

package lv.brain.gradle.distributor

import org.gradle.api.logging.LogLevel
import org.gradle.api.logging.Logger
import java.io.File
import java.io.PrintWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * The detail logs of a distributor task, one file per part (`identity.log`, `dependencies.log`, ...) in [dir].
 *
 * The [logger] of a part writes to the build log as before and, at every level down to `info`, to the file of the
 * part, so the files hold the whole story also when the build runs without `--info`. Files of an earlier run that
 * this run does not write are deleted when the first file is opened, so the folder never mixes two runs.
 *
 * @param dir the folder of the files, or `null` for no files.
 * @param task the name of the task, for the first line of every file.
 */
internal class VendorLogs(private val dir: File?, private val gradle: Logger, private val task: String) : AutoCloseable {
    private val writers = LinkedHashMap<String, PrintWriter>()
    private var cleaned = false

    /** A logger that writes to the build log and to `<part>.log`. */
    fun logger(part: String): Logger = if (dir == null) gradle else PartLogger(gradle) { level, text -> write(part, level, text) }

    /** Writes [text] to `<part>.log` only. */
    @Synchronized
    fun text(part: String, text: String) {
        writer(part)?.println(text)
    }

    /** The files written so far, in the order they were opened. */
    @get:Synchronized
    val files: List<File> get() = writers.keys.mapNotNull { part -> dir?.let { File(it, "$part.log") } }

    /** Tells in the build log where the files are. */
    fun announce() {
        val written = files.ifEmpty { return }
        close()
        gradle.lifecycle(
            "Vendor details of {}: {} ({})", task, dir!!.absolutePath,
            written.joinToString(", ") { it.name }
        )
    }

    @Synchronized
    override fun close() {
        writers.values.forEach { it.close() }
    }

    @Synchronized
    private fun write(part: String, level: LogLevel, text: String) {
        val tag = when (level) {
            LogLevel.ERROR -> "ERROR"
            LogLevel.WARN -> "WARN "
            LogLevel.QUIET, LogLevel.LIFECYCLE -> "     "
            else -> "info "
        }
        writer(part)?.println(text.lines().joinToString("\n") { "$tag $it" })
    }

    private fun writer(part: String): PrintWriter? {
        val folder = dir ?: return null
        writers[part]?.let { return it }
        if (!cleaned) {
            folder.mkdirs()
            folder.listFiles { f -> f.isFile && f.name.endsWith(".log") && f.name in OWNED[task].orEmpty() }?.forEach { it.delete() }
            cleaned = true
        }
        val writer = PrintWriter(File(folder, "$part.log").bufferedWriter(), true)
        writer.println("# $part of $task, ${LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME)}")
        writers[part] = writer
        return writer
    }

    companion object {
        const val JARS = "jars"
        const val IDENTITY = "identity"
        const val DEPENDENCIES = "dependencies"
        const val DEPENDENCY_MAP = "dependency-map"
        const val CHECKS = "checks"
        const val IDENTIFY = "identify"

        /** The files each task writes, so a task deletes only its own files of an earlier run. */
        private val OWNED = mapOf(
            "resolveVendorModules" to setOf(JARS, IDENTITY, DEPENDENCIES, DEPENDENCY_MAP, CHECKS).map { "$it.log" }.toSet(),
            "identifyVendorJars" to setOf("$IDENTIFY.log")
        )
    }
}

/** Forwards to [delegate] and hands every message from `info` up, formatted, to [sink]. */
private class PartLogger(private val delegate: Logger, private val sink: (LogLevel, String) -> Unit) : Logger by delegate {
    private fun emit(level: LogLevel, format: String?, args: Array<out Any?>) {
        sink(level, format(format.orEmpty(), args))
    }

    override fun info(msg: String?) { delegate.info(msg); emit(LogLevel.INFO, msg, emptyArray()) }
    override fun info(format: String?, arg: Any?) { delegate.info(format, arg); emit(LogLevel.INFO, format, arrayOf(arg)) }
    override fun info(format: String?, arg1: Any?, arg2: Any?) { delegate.info(format, arg1, arg2); emit(LogLevel.INFO, format, arrayOf(arg1, arg2)) }
    override fun info(format: String?, vararg arguments: Any?) { delegate.info(format, *arguments); emit(LogLevel.INFO, format, arguments) }
    override fun info(msg: String?, t: Throwable?) { delegate.info(msg, t); emit(LogLevel.INFO, msg, arrayOf(t)) }

    override fun warn(msg: String?) { delegate.warn(msg); emit(LogLevel.WARN, msg, emptyArray()) }
    override fun warn(format: String?, arg: Any?) { delegate.warn(format, arg); emit(LogLevel.WARN, format, arrayOf(arg)) }
    override fun warn(format: String?, arg1: Any?, arg2: Any?) { delegate.warn(format, arg1, arg2); emit(LogLevel.WARN, format, arrayOf(arg1, arg2)) }
    override fun warn(format: String?, vararg arguments: Any?) { delegate.warn(format, *arguments); emit(LogLevel.WARN, format, arguments) }
    override fun warn(msg: String?, t: Throwable?) { delegate.warn(msg, t); emit(LogLevel.WARN, msg, arrayOf(t)) }

    override fun error(msg: String?) { delegate.error(msg); emit(LogLevel.ERROR, msg, emptyArray()) }
    override fun error(format: String?, arg: Any?) { delegate.error(format, arg); emit(LogLevel.ERROR, format, arrayOf(arg)) }
    override fun error(format: String?, arg1: Any?, arg2: Any?) { delegate.error(format, arg1, arg2); emit(LogLevel.ERROR, format, arrayOf(arg1, arg2)) }
    override fun error(format: String?, vararg arguments: Any?) { delegate.error(format, *arguments); emit(LogLevel.ERROR, format, arguments) }
    override fun error(msg: String?, t: Throwable?) { delegate.error(msg, t); emit(LogLevel.ERROR, msg, arrayOf(t)) }

    override fun lifecycle(message: String?) { delegate.lifecycle(message); emit(LogLevel.LIFECYCLE, message, emptyArray()) }
    override fun lifecycle(message: String?, vararg objects: Any?) { delegate.lifecycle(message, *objects); emit(LogLevel.LIFECYCLE, message, objects) }
    override fun lifecycle(message: String?, throwable: Throwable?) { delegate.lifecycle(message, throwable); emit(LogLevel.LIFECYCLE, message, arrayOf(throwable)) }

    override fun quiet(message: String?) { delegate.quiet(message); emit(LogLevel.QUIET, message, emptyArray()) }
    override fun quiet(message: String?, vararg objects: Any?) { delegate.quiet(message, *objects); emit(LogLevel.QUIET, message, objects) }
    override fun quiet(message: String?, throwable: Throwable?) { delegate.quiet(message, throwable); emit(LogLevel.QUIET, message, arrayOf(throwable)) }

    override fun log(level: LogLevel, message: String?) { delegate.log(level, message); if (level >= LogLevel.INFO) emit(level, message, emptyArray()) }
    override fun log(level: LogLevel, message: String?, vararg objects: Any?) {
        delegate.log(level, message, *objects)
        if (level >= LogLevel.INFO) emit(level, message, objects)
    }
    override fun log(level: LogLevel, message: String?, throwable: Throwable?) {
        delegate.log(level, message, throwable)
        if (level >= LogLevel.INFO) emit(level, message, arrayOf(throwable))
    }

    companion object {
        /** SLF4J style: each `{}` takes the next argument; a last [Throwable] argument left over is appended. */
        fun format(pattern: String, args: Array<out Any?>): String {
            val out = StringBuilder()
            var next = 0
            var i = 0
            while (i < pattern.length) {
                if (pattern.startsWith("{}", i) && next < args.size) {
                    out.append(args[next++].toString())
                    i += 2
                } else {
                    out.append(pattern[i++])
                }
            }
            val rest = args.drop(next).filterIsInstance<Throwable>()
            rest.forEach { out.append('\n').append(it.toString()) }
            return out.toString()
        }
    }
}
