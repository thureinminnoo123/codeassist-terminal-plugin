package com.terminal.plugin.engine

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.zip.ZipFile

/** One published bootstrap. Nothing is unpacked unless the download matches [sha256]. */
class BootstrapRelease(val url: String, val sha256: String, val size: Long, val unpackedSize: Long) {
    companion object {
        val current = BootstrapRelease(
            url = "https://github.com/thureinminnoo123/cat-terminal-packages/releases/download/" +
                "bootstrap-v3/bootstrap-aarch64.zip",
            sha256 = "3b1e7c101dae0f5263cebeba064bb3aab2558d82e27dd2ebb2a89d68f1d0f762",
            size = 61_888_545L,
            unpackedSize = 158_946_143L,
        )
    }
}

enum class InstallPhase { DOWNLOADING, VERIFYING, EXTRACTING, CONFIGURING }

enum class InstallState {
    /** A finished installation, from this installer or made by hand. It is never touched. */
    INSTALLED,

    /** Nothing there, or only what an interrupted run of this installer left. */
    MISSING,

    /** A prefix this installer didn't make, without a usable bash. It is left for the user to deal with. */
    BLOCKED,
}

class InstallCancelled : IOException("Cancelled")

/** What the installer needs from the system, so that the rest of it runs anywhere. */
interface InstallPlatform {
    fun symlink(target: String, link: File)
    fun makeExecutable(file: File)

    /** Runs the bootstrap's own setup script in the installed [prefix]. Throws if it fails. */
    fun runSecondStage(prefix: File, script: File)
}

/**
 * Downloads, checks and unpacks a bootstrap into `<files>/usr`. The packages only work at that path.
 *
 * The files are unpacked beside it and moved into place in one step. A marker stays inside the new prefix
 * until its setup has finished, so a half-made one is recognised and can safely be replaced.
 */
class BootstrapInstaller(
    private val files: File,
    private val release: BootstrapRelease,
    private val platform: InstallPlatform,
    private val connect: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
) {
    private val prefix = File(files, "usr")
    private val staging = File(files, "usr-staging")
    private val archive = File(files, "cat-bootstrap-${release.sha256.take(12)}.zip")
    private val partial = File(archive.path + ".part")

    fun state(): InstallState = when {
        File(prefix, INCOMPLETE_MARKER).isFile -> InstallState.MISSING
        File(prefix, "bin/bash").isFile -> InstallState.INSTALLED
        // The shell makes `tmp` itself, so a prefix holding only that is as good as none.
        prefix.list().orEmpty().any { it != "tmp" } -> InstallState.BLOCKED
        else -> InstallState.MISSING
    }

    /** Blocks until the bootstrap is ready. [progress] gets bytes for downloading, entries for extracting. */
    fun install(progress: (InstallPhase, Long, Long) -> Unit, cancelled: () -> Boolean) {
        when (state()) {
            InstallState.INSTALLED -> return
            InstallState.BLOCKED -> throw IOException(
                "${prefix.path} already has files but no bash. Move or delete that folder first.",
            )
            InstallState.MISSING -> Unit
        }
        fun check() {
            if (cancelled()) throw InstallCancelled()
        }
        if (!files.isDirectory && !files.mkdirs()) throw IOException("Cannot use ${files.path}")

        if (!archive.isFile || archive.length() != release.size) {
            checkSpace((release.size - partial.length()).coerceAtLeast(0) + release.unpackedSize)
            download(progress, ::check)
        } else {
            checkSpace(release.unpackedSize)
        }

        progress(InstallPhase.VERIFYING, 0, 0)
        if (sha256(archive, ::check) != release.sha256) {
            archive.delete()
            throw IOException("The downloaded file is damaged (SHA-256 differs). It was deleted; try again.")
        }

        delete(staging)
        try {
            extract(progress, ::check)
            check()
        } catch (e: Exception) {
            delete(staging)
            throw e
        }

        // Only a missing or unfinished prefix gets this far.
        delete(prefix)
        if (!staging.renameTo(prefix)) throw IOException("Could not move the new files into ${prefix.path}")

        // From here the run finishes or fails; stopping half-way would leave packages unconfigured.
        progress(InstallPhase.CONFIGURING, 0, 0)
        try {
            platform.runSecondStage(prefix, File(prefix, SECOND_STAGE))
            if (!File(prefix, INCOMPLETE_MARKER).delete()) throw IOException("Could not finish the setup")
        } catch (e: Exception) {
            delete(prefix) // it still has the marker: this run made it, and nothing has used it
            throw e
        }
        archive.delete()
    }

    private fun checkSpace(needed: Long) {
        val free = files.usableSpace
        val wanted = needed + SPARE_BYTES
        if (free < wanted) {
            throw IOException("Not enough free space: ${megabytes(wanted)} needed, ${megabytes(free)} free.")
        }
    }

    /** Continues a partial download when the server allows it. */
    private fun download(progress: (InstallPhase, Long, Long) -> Unit, check: () -> Unit) {
        if (partial.length() > release.size) partial.delete()
        if (partial.length() < release.size) {
            val have = partial.length()
            val connection = connect(release.url)
            try {
                connection.connectTimeout = 20_000
                connection.readTimeout = 30_000
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
                val code = connection.responseCode
                val resumed = have > 0 && code == HttpURLConnection.HTTP_PARTIAL &&
                    connection.getHeaderField("Content-Range").orEmpty().startsWith("bytes $have-")
                if (!resumed && code != HttpURLConnection.HTTP_OK) {
                    partial.delete()
                    throw IOException("Download failed (HTTP $code). Try again.")
                }
                connection.inputStream.use { input ->
                    RandomAccessFile(partial, "rw").use { output ->
                        var done = if (resumed) have else 0L
                        output.setLength(done)
                        output.seek(done)
                        var reported = done
                        progress(InstallPhase.DOWNLOADING, done, release.size)
                        copy(input, check) { buffer, count ->
                            done += count
                            if (done > release.size) throw IOException("The download is larger than expected")
                            output.write(buffer, 0, count)
                            if (done - reported >= REPORT_BYTES || done == release.size) {
                                reported = done
                                progress(InstallPhase.DOWNLOADING, done, release.size)
                            }
                        }
                    }
                }
            } finally {
                connection.disconnect()
            }
        }
        if (partial.length() != release.size) throw IOException("The download stopped early. Try again to continue.")
        archive.delete()
        if (!partial.renameTo(archive)) throw IOException("Could not save the download")
    }

    private fun sha256(file: File, check: () -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            copy(input, check) { buffer, count -> digest.update(buffer, 0, count) }
        }
        return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun copy(input: InputStream, check: () -> Unit, write: (ByteArray, Int) -> Unit) {
        val buffer = ByteArray(64 * 1024)
        while (true) {
            check()
            val count = input.read(buffer)
            if (count < 0) return
            write(buffer, count)
        }
    }

    private fun extract(progress: (InstallPhase, Long, Long) -> Unit, check: () -> Unit) {
        if (!staging.mkdirs()) throw IOException("Could not create ${staging.path}")
        ZipFile(archive).use { zip ->
            val total = zip.size().toLong()
            var done = 0L
            var links: List<String>? = null
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                check()
                val entry = entries.nextElement()
                if (entry.name == SYMLINKS) {
                    links = zip.getInputStream(entry).bufferedReader(Charsets.UTF_8).use { it.readLines() }
                } else {
                    val target = inside(staging, entry.name)
                    if (entry.isDirectory) {
                        makeDirectory(target)
                    } else {
                        makeDirectory(target.parentFile!!)
                        zip.getInputStream(entry).use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                        if (isProgram(entry.name)) platform.makeExecutable(target)
                    }
                }
                done++
                if (done % 100 == 0L || done == total) progress(InstallPhase.EXTRACTING, done, total)
            }
            // After every file, so that no file is ever written through a link.
            val list = links ?: throw IOException("The bootstrap has no $SYMLINKS")
            for (line in list) {
                if (line.length == 0) continue
                check()
                val parts = line.split("←")
                if (parts.size != 2) throw IOException("Bad line in $SYMLINKS: $line")
                val (target, path) = parts
                if (target.startsWith("/") && !target.startsWith("${prefix.path}/")) {
                    throw IOException("A link points outside the prefix: $target")
                }
                val link = inside(staging, path.removePrefix("./"))
                makeDirectory(link.parentFile!!)
                platform.symlink(target, link)
            }
        }
        val marker = File(staging, INCOMPLETE_MARKER)
        makeDirectory(marker.parentFile!!)
        marker.writeText("setup not finished\n")
        makeDirectory(File(staging, "tmp"))
    }

    private fun inside(root: File, name: String): File {
        val parts = name.split('/')
        if (name.length == 0 || name.startsWith("/") || ".." in parts) {
            throw IOException("Unsafe path in the bootstrap: $name")
        }
        return File(root, name)
    }

    private fun makeDirectory(directory: File) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Could not create ${directory.path}")
    }

    private fun isProgram(name: String): Boolean =
        name.startsWith("bin/") || name.startsWith("libexec/") || name.startsWith("lib/apt/") ||
            name.startsWith("var/lib/dpkg/info/") && PACKAGE_SCRIPTS.any { name.endsWith(it) } ||
            name.startsWith("etc/termux/termux-bootstrap/")

    /** Removes a tree without ever following a symbolic link out of it. */
    private fun delete(tree: File) {
        val root = tree.toPath()
        if (!Files.exists(root, LinkOption.NOFOLLOW_LINKS)) return
        Files.walkFileTree(
            root,
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    Files.delete(file)
                    return FileVisitResult.CONTINUE
                }

                override fun postVisitDirectory(dir: Path, exc: IOException?): FileVisitResult {
                    if (exc != null) throw exc
                    Files.delete(dir)
                    return FileVisitResult.CONTINUE
                }
            },
        )
    }

    companion object {
        const val INCOMPLETE_MARKER = "var/.cat-setup-incomplete"
        private const val SECOND_STAGE = "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
        private const val SYMLINKS = "SYMLINKS.txt"
        private const val SPARE_BYTES = 64L * 1024 * 1024
        private const val REPORT_BYTES = 256L * 1024
        private val PACKAGE_SCRIPTS = listOf(".preinst", ".postinst", ".prerm", ".postrm")

        fun megabytes(bytes: Long): String = "${(bytes + 999_999) / 1_000_000} MB"
    }
}
