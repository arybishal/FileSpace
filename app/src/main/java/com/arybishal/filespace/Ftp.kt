package com.arybishal.filespace

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Built-in FTP server (v0.1.8, user reference 2026-12-25).
 * Pure java.io/java.net — no Android imports — so path containment,
 * auth and the wire protocol are unit-tested over loopback sockets
 * against temporary folders only (FtpTest).
 *
 * Security (SPEC: off by default, password-protected, stops when
 * not in use; plain FTP is unencrypted and the UI warns):
 * - never starts on its own; only the Start button starts it
 * - anonymous login is always refused; a password is required
 *   (user-set, stored only as a salted hash, or generated per start)
 * - every path is canonicalised and must stay inside the root —
 *   "..", absolute paths and symlinks cannot escape
 * - passive data connections only from the same IP as the control
 *   connection; active PORT likewise pinned to that IP (no bounce)
 * - bounded clients (4), bounded command lines, idle + inactivity
 *   auto-stop, uploads land via temp file + rename
 */

data class FtpConfig(
    val port: Int = 2121,
    val username: String = "filespace",
    /** Salted SHA-256 of the user-set password; null = generate per start. */
    val passwordSalt: String? = null,
    val passwordHash: String? = null,
    val rootPath: String = "",
    val readOnly: Boolean = false,
) {
    val hasUserPassword: Boolean get() = passwordHash != null && passwordSalt != null
}

fun ftpConfigError(port: Int, username: String): String? = when {
    port !in 1024..65535 ->
        "Port must be 1024–65535 (ports below 1024 need root on Android)"
    username.isBlank() -> "Username cannot be empty"
    username.any { it.isWhitespace() || it == ':' || it.code < 32 } ->
        "Username cannot contain spaces or colons"
    username.equals("anonymous", true) || username.equals("ftp", true) ->
        "That username is reserved for anonymous login, which FileSpace never allows"
    else -> null
}

private val PASSWORD_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZabcdefghjkmnpqrstuvwxyz23456789"

fun generateFtpPassword(random: SecureRandom = SecureRandom(), length: Int = 10): String =
    buildString { repeat(length) { append(PASSWORD_CHARS[random.nextInt(PASSWORD_CHARS.length)]) } }

fun ftpPasswordHash(salt: String, password: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("$salt:$password".toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}

fun newFtpSalt(random: SecureRandom = SecureRandom()): String =
    ByteArray(16).also { random.nextBytes(it) }.joinToString("") { "%02x".format(it) }

/** Constant-time credential check. Anonymous is never accepted. */
fun ftpCredentialsOk(config: FtpConfig, user: String?, password: String?,
                     generatedPassword: String?): Boolean {
    if (user.isNullOrEmpty() || password.isNullOrEmpty()) return false
    if (user.equals("anonymous", true) || user.equals("ftp", true)) return false
    if (!constantTimeEquals(user, config.username)) return false
    return if (config.hasUserPassword) {
        constantTimeEquals(
            ftpPasswordHash(config.passwordSalt!!, password), config.passwordHash!!)
    } else {
        generatedPassword != null && constantTimeEquals(password, generatedPassword)
    }
}

fun constantTimeEquals(a: String, b: String): Boolean =
    MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

/** "RETR  some file.txt" -> ("RETR", "some file.txt"). */
fun parseFtpCommand(line: String): Pair<String, String> {
    val trimmed = line.trimEnd('\r', '\n')
    val space = trimmed.indexOf(' ')
    return if (space < 0) trimmed.uppercase(Locale.ROOT) to ""
    else trimmed.substring(0, space).uppercase(Locale.ROOT) to
        trimmed.substring(space + 1).trimStart(' ')
}

/**
 * Resolve an FTP path argument against the virtual cwd ("/" = root).
 * Returns the real file, guaranteed inside [root] by canonical path,
 * or null when it would escape (via "..", an absolute path outside,
 * or a symlink pointing out). For a not-yet-existing final component
 * (upload/mkdir/rename target) the parent must exist inside root and
 * the final name must be a single safe component.
 */
fun resolveFtpPath(root: File, cwd: String, arg: String): File? {
    val rootCanon = runCatching { root.canonicalFile }.getOrNull() ?: return null
    val virtual = when {
        arg.isEmpty() -> cwd
        arg.startsWith("/") -> arg
        else -> (if (cwd.endsWith("/")) cwd else "$cwd/") + arg
    }
    // Lexically normalise "." / ".." inside the virtual tree first.
    val parts = ArrayDeque<String>()
    for (seg in virtual.split('/')) {
        when (seg) {
            "", "." -> {}
            ".." -> if (parts.isNotEmpty()) parts.removeLast()
            else -> {
                if (seg.contains('\u0000')) return null
                parts.addLast(seg)
            }
        }
    }
    var file = rootCanon
    for (seg in parts) file = File(file, seg)
    val canon = runCatching { file.canonicalFile }.getOrNull() ?: return null
    if (canon == rootCanon) return canon
    val prefix = rootCanon.path + File.separator
    if (canon.path.startsWith(prefix)) return canon
    // Non-existing final component: canonicalFile resolves the parent
    // chain, so an escape here means a symlinked parent points out.
    return null
}

/** Virtual path of [file] relative to [root] ("/" for the root). */
fun ftpVirtualPath(root: File, file: File): String {
    val rootCanon = runCatching { root.canonicalFile }.getOrNull() ?: return "/"
    val canon = runCatching { file.canonicalFile }.getOrNull() ?: return "/"
    if (canon == rootCanon) return "/"
    val prefix = rootCanon.path + File.separator
    return if (canon.path.startsWith(prefix))
        "/" + canon.path.removePrefix(prefix).replace(File.separatorChar, '/')
    else "/"
}

/** Unix-style LIST line. Names with newlines cannot occur on disk. */
fun ftpListLine(file: File, now: Long = System.currentTimeMillis()): String {
    val perms = if (file.isDirectory) "drwxr-xr-x" else "-rw-r--r--"
    val size = if (file.isDirectory) 0 else runCatching { file.length() }.getOrDefault(0)
    val modified = runCatching { file.lastModified() }.getOrDefault(0)
    val sixMonths = 182L * 24 * 60 * 60 * 1000
    val fmt = if (modified > 0 && now - modified in 0..sixMonths)
        SimpleDateFormat("MMM dd HH:mm", Locale.US)
    else SimpleDateFormat("MMM dd  yyyy", Locale.US)
    val date = if (modified > 0) fmt.format(Date(modified)) else "Jan 01  1970"
    return "$perms 1 owner group $size $date ${file.name}"
}

fun ftpMlsdLine(file: File): String {
    val type = if (file.isDirectory) "dir" else "file"
    val size = if (file.isDirectory) 0 else runCatching { file.length() }.getOrDefault(0)
    val modify = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
        .format(Date(runCatching { file.lastModified() }.getOrDefault(0)))
    return "type=$type;size=$size;modify=$modify; ${file.name}"
}

class FtpServer(
    private val config: FtpConfig,
    private val root: File,
    /** Plaintext only when generated for this start (shown in UI). */
    val generatedPassword: String?,
    private val idleStopMs: Long = 15 * 60 * 1000,
    private val onStateChanged: () -> Unit = {},
    private val onMutated: (String) -> Unit = {},
) {
    private val running = AtomicBoolean(false)
    private var serverSocket: ServerSocket? = null
    private val clientSlots = Semaphore(4)
    private val activeClients = AtomicInteger(0)
    @Volatile private var lastActivityMs = System.currentTimeMillis()
    private val sessions = mutableSetOf<Socket>()

    val isRunning: Boolean get() = running.get()
    val boundPort: Int get() = serverSocket?.localPort ?: config.port
    val clientCount: Int get() = activeClients.get()

    /** Binds and starts accept + inactivity threads. Throws on bind failure. */
    fun start() {
        check(root.isDirectory) { "FTP root folder does not exist: ${root.path}" }
        val socket = ServerSocket(config.port)
        socket.reuseAddress = true
        socket.soTimeout = 1000
        serverSocket = socket
        running.set(true)
        lastActivityMs = System.currentTimeMillis()
        Thread({ acceptLoop(socket) }, "filespace-ftp-accept").apply { isDaemon = true }.start()
        Thread({ idleLoop() }, "filespace-ftp-idle").apply { isDaemon = true }.start()
        onStateChanged()
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { serverSocket?.close() }
        synchronized(sessions) { sessions.toList() }.forEach { runCatching { it.close() } }
        onStateChanged()
    }

    private fun idleLoop() {
        while (running.get()) {
            Thread.sleep(5000)
            if (running.get() && activeClients.get() == 0 &&
                System.currentTimeMillis() - lastActivityMs > idleStopMs) {
                stop() // spec: stops when not in use
                return
            }
        }
    }

    private fun acceptLoop(socket: ServerSocket) {
        while (running.get()) {
            val client = try {
                socket.accept()
            } catch (_: SocketTimeoutException) {
                continue
            } catch (_: IOException) {
                break
            }
            if (!clientSlots.tryAcquire()) {
                runCatching {
                    client.getOutputStream().write(
                        "421 Too many connections, try again later\r\n".toByteArray())
                    client.close()
                }
                continue
            }
            lastActivityMs = System.currentTimeMillis()
            activeClients.incrementAndGet()
            synchronized(sessions) { sessions.add(client) }
            onStateChanged()
            Thread({
                try {
                    FtpSession(client).run()
                } catch (_: Exception) {
                    // Client vanished / protocol error: session ends.
                } finally {
                    runCatching { client.close() }
                    synchronized(sessions) { sessions.remove(client) }
                    activeClients.decrementAndGet()
                    clientSlots.release()
                    lastActivityMs = System.currentTimeMillis()
                    onStateChanged()
                }
            }, "filespace-ftp-client").apply { isDaemon = true }.start()
        }
    }

    private inner class FtpSession(private val socket: Socket) {
        private val input = BufferedInputStream(socket.getInputStream())
        private val output = BufferedOutputStream(socket.getOutputStream())
        private var user: String? = null
        private var authed = false
        private var authFailures = 0
        private var cwd = "/"
        private var passive: ServerSocket? = null
        private var activeTarget: Pair<InetAddress, Int>? = null
        private var renameFrom: File? = null
        private var restartAt = 0L

        fun run() {
            socket.soTimeout = 120_000 // idle control connection drops
            reply(220, "FileSpace FTP ready")
            while (running.get()) {
                val line = readCommandLine() ?: break
                lastActivityMs = System.currentTimeMillis()
                val (cmd, arg) = parseFtpCommand(line)
                if (!handle(cmd, arg)) break
            }
            closePassive()
        }

        /** Bounded line reader: a command line over 4 KB ends the session. */
        private fun readCommandLine(): String? {
            val buf = java.io.ByteArrayOutputStream()
            while (true) {
                val b = input.read()
                if (b < 0) return null
                if (b == '\n'.code)
                    return buf.toByteArray().toString(Charsets.UTF_8).trimEnd('\r')
                if (b != '\r'.code) {
                    buf.write(b)
                    if (buf.size() > 4096) return null
                }
            }
        }

        private fun reply(code: Int, text: String) {
            output.write("$code $text\r\n".toByteArray(Charsets.UTF_8))
            output.flush()
        }

        private fun replyMulti(code: Int, lines: List<String>) {
            lines.forEachIndexed { i, line ->
                val sep = if (i == lines.lastIndex) " " else "-"
                output.write("$code$sep$line\r\n".toByteArray(Charsets.UTF_8))
            }
            output.flush()
        }

        private fun closePassive() {
            runCatching { passive?.close() }
            passive = null
        }

        /** Data connection: passive accept or active connect, IP-pinned. */
        private fun openData(): Socket? {
            val p = passive
            if (p != null) {
                passive = null
                return try {
                    p.soTimeout = 30_000
                    val data = p.accept()
                    runCatching { p.close() }
                    if (data.inetAddress != socket.inetAddress) {
                        runCatching { data.close() }
                        reply(425, "Data connection from unexpected address refused")
                        null
                    } else data
                } catch (_: IOException) {
                    runCatching { p.close() }
                    reply(425, "Cannot open data connection")
                    null
                }
            }
            val target = activeTarget
            if (target != null) {
                activeTarget = null
                return try {
                    Socket(target.first, target.second).apply { soTimeout = 60_000 }
                } catch (_: IOException) {
                    reply(425, "Cannot open data connection")
                    null
                }
            }
            reply(425, "Use PASV or PORT first")
            return null
        }

        private fun requireAuth(): Boolean {
            if (!authed) reply(530, "Please login with USER and PASS")
            return authed
        }

        private fun requireWrite(): Boolean {
            if (config.readOnly) reply(550, "Server is read-only")
            return !config.readOnly
        }

        /** Returns false to end the session. */
        private fun handle(cmd: String, arg: String): Boolean {
            when (cmd) {
                "USER" -> {
                    user = arg
                    authed = false
                    reply(331, "Password required")
                }
                "PASS" -> {
                    if (ftpCredentialsOk(config, user, arg, generatedPassword)) {
                        authed = true
                        reply(230, "Login successful")
                    } else {
                        authed = false
                        authFailures++
                        reply(530, "Login incorrect")
                        if (authFailures >= 5) return false
                    }
                }
                "QUIT" -> { reply(221, "Goodbye"); return false }
                "NOOP" -> reply(200, "OK")
                "SYST" -> reply(215, "UNIX Type: L8")
                "FEAT" -> replyMulti(211, listOf(
                    "Features:", " UTF8", " MLST type*;size*;modify*;", " SIZE",
                    " MDTM", " REST STREAM", "End"))
                "OPTS" -> reply(200, "OK")
                "TYPE" -> reply(200, "Type set")
                "MODE" -> if (arg.equals("S", true)) reply(200, "Mode set")
                          else reply(504, "Only stream mode")
                "STRU" -> if (arg.equals("F", true)) reply(200, "Structure set")
                          else reply(504, "Only file structure")
                "HELP" -> reply(214, "FileSpace FTP: LIST NLST MLSD RETR STOR DELE MKD RMD RNFR RNTO")
                else -> {
                    if (!requireAuth()) return true
                    handleAuthed(cmd, arg)
                }
            }
            return true
        }

        private fun handleAuthed(cmd: String, arg: String) {
            when (cmd) {
                "PWD", "XPWD" -> reply(257, "\"${cwd.replace("\"", "\"\"")}\" is the current directory")
                "CWD" -> {
                    val target = resolveFtpPath(root, cwd, arg)
                    if (target != null && target.isDirectory) {
                        cwd = ftpVirtualPath(root, target)
                        reply(250, "Directory changed to $cwd")
                    } else reply(550, "Failed to change directory")
                }
                "CDUP", "XCUP" -> {
                    cwd = cwd.substringBeforeLast('/').ifEmpty { "/" }
                    reply(250, "Directory changed to $cwd")
                }
                "PASV" -> {
                    closePassive(); activeTarget = null
                    val server = ServerSocket(0)
                    passive = server
                    val ip = socket.localAddress.hostAddress ?: "127.0.0.1"
                    val parts = ip.split('.')
                    if (parts.size != 4) {
                        closePassive()
                        reply(425, "Passive mode unavailable on this network")
                    } else {
                        val port = server.localPort
                        reply(227, "Entering Passive Mode (${parts.joinToString(",")}," +
                            "${port / 256},${port % 256})")
                    }
                }
                "EPSV" -> {
                    closePassive(); activeTarget = null
                    val server = ServerSocket(0)
                    passive = server
                    reply(229, "Entering Extended Passive Mode (|||${server.localPort}|)")
                }
                "PORT" -> {
                    val nums = arg.split(',').mapNotNull { it.trim().toIntOrNull() }
                    val ip = if (nums.size == 6) nums.take(4).joinToString(".") else ""
                    // Bounce protection: active data may only go back
                    // to the control connection's own address.
                    if (nums.size != 6 || ip != socket.inetAddress.hostAddress) {
                        reply(425, "PORT address must match your connection address")
                    } else {
                        closePassive()
                        activeTarget = socket.inetAddress to (nums[4] * 256 + nums[5])
                        reply(200, "PORT command successful")
                    }
                }
                "EPRT" -> reply(504, "Use PASV or PORT")
                "LIST", "NLST", "MLSD" -> listCommand(cmd, arg)
                "MLST" -> {
                    val target = resolveFtpPath(root, cwd, arg.ifEmpty { cwd })
                    if (target == null || !target.exists()) reply(550, "Not found")
                    else replyMulti(250, listOf(" Listing ${ftpVirtualPath(root, target)}",
                        " ${ftpMlsdLine(target)}", "End"))
                }
                "SIZE" -> {
                    val target = resolveFtpPath(root, cwd, arg)
                    if (target != null && target.isFile) reply(213, "${target.length()}")
                    else reply(550, "Not a file")
                }
                "MDTM" -> {
                    val target = resolveFtpPath(root, cwd, arg)
                    if (target != null && target.exists()) {
                        val fmt = SimpleDateFormat("yyyyMMddHHmmss", Locale.US)
                        reply(213, fmt.format(Date(target.lastModified())))
                    } else reply(550, "Not found")
                }
                "REST" -> {
                    val at = arg.toLongOrNull()
                    if (at != null && at >= 0) { restartAt = at; reply(350, "Restart position accepted") }
                    else reply(501, "Bad restart position")
                }
                "RETR" -> retr(arg)
                "STOR" -> if (requireWrite()) stor(arg, append = false)
                "APPE" -> if (requireWrite()) stor(arg, append = true)
                "DELE" -> if (requireWrite()) {
                    val target = resolveFtpPath(root, cwd, arg)
                    when {
                        target == null || !target.isFile -> reply(550, "File not found")
                        target.delete() -> { onMutated(target.path); reply(250, "Deleted") }
                        else -> reply(550, "Delete failed (permission or read-only)")
                    }
                }
                "MKD", "XMKD" -> if (requireWrite()) {
                    val target = resolveFtpPath(root, cwd, arg)
                    when {
                        target == null -> reply(550, "Invalid path")
                        target.exists() -> reply(550, "Already exists")
                        target.mkdir() -> {
                            onMutated(target.path)
                            reply(257, "\"${ftpVirtualPath(root, target)}\" created")
                        }
                        else -> reply(550, "Create folder failed")
                    }
                }
                "RMD", "XRMD" -> if (requireWrite()) {
                    val target = resolveFtpPath(root, cwd, arg)
                    when {
                        target == null || !target.isDirectory -> reply(550, "Folder not found")
                        target.canonicalFile == root.canonicalFile ->
                            reply(550, "Cannot remove the root folder")
                        (target.list()?.isNotEmpty() == true) ->
                            reply(550, "Folder is not empty")
                        target.delete() -> { onMutated(target.path); reply(250, "Removed") }
                        else -> reply(550, "Remove failed")
                    }
                }
                "RNFR" -> {
                    val target = resolveFtpPath(root, cwd, arg)
                    if (target != null && target.exists() &&
                        target.canonicalFile != root.canonicalFile) {
                        renameFrom = target
                        reply(350, "Ready for RNTO")
                    } else reply(550, "Not found")
                }
                "RNTO" -> if (requireWrite()) {
                    val from = renameFrom
                    renameFrom = null
                    val to = resolveFtpPath(root, cwd, arg)
                    when {
                        from == null -> reply(503, "Send RNFR first")
                        to == null || to.exists() -> reply(550, "Target exists or is invalid")
                        from.renameTo(to) -> {
                            onMutated(from.path); onMutated(to.path)
                            reply(250, "Renamed")
                        }
                        else -> reply(550, "Rename failed")
                    }
                }
                "STAT" -> reply(211, "FileSpace FTP, $cwd, ${if (config.readOnly) "read-only" else "read-write"}")
                else -> reply(502, "Command not implemented")
            }
        }

        private fun listCommand(cmd: String, arg: String) {
            // Clients send flags like "LIST -a"; drop leading flags.
            val pathArg = arg.split(' ').filterNot { it.startsWith("-") }
                .joinToString(" ")
            val target = resolveFtpPath(root, cwd, pathArg)
            if (target == null || !target.exists()) {
                reply(550, "Not found"); closePassive(); return
            }
            val entries = if (target.isDirectory) {
                (runCatching { target.listFiles() }.getOrNull() ?: emptyArray())
                    .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase(Locale.ROOT) }))
            } else listOf(target)
            reply(150, "Opening data connection")
            val data = openData() ?: return
            try {
                BufferedOutputStream(data.getOutputStream()).use { out ->
                    for (entry in entries) {
                        val line = when (cmd) {
                            "NLST" -> entry.name
                            "MLSD" -> ftpMlsdLine(entry)
                            else -> ftpListLine(entry)
                        }
                        out.write("$line\r\n".toByteArray(Charsets.UTF_8))
                    }
                }
                reply(226, "Directory send OK")
            } catch (_: IOException) {
                reply(426, "Transfer aborted")
            } finally {
                runCatching { data.close() }
            }
        }

        private fun retr(arg: String) {
            val target = resolveFtpPath(root, cwd, arg)
            if (target == null || !target.isFile) {
                reply(550, "File not found"); closePassive(); return
            }
            reply(150, "Opening data connection for ${target.name} (${target.length()} bytes)")
            val data = openData() ?: return
            try {
                FileInputStream(target).use { fileIn ->
                    if (restartAt > 0) fileIn.skip(restartAt)
                    restartAt = 0
                    BufferedOutputStream(data.getOutputStream()).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = fileIn.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            lastActivityMs = System.currentTimeMillis()
                        }
                    }
                }
                reply(226, "Transfer complete")
            } catch (_: IOException) {
                reply(426, "Transfer aborted")
            } finally {
                runCatching { data.close() }
            }
        }

        private fun stor(arg: String, append: Boolean) {
            val target = resolveFtpPath(root, cwd, arg)
            val parent = target?.parentFile
            if (target == null || parent == null || !parent.isDirectory ||
                target.isDirectory) {
                reply(550, "Invalid upload path"); closePassive(); return
            }
            reply(150, "Opening data connection")
            val data = openData() ?: return
            // Temp file in the same folder + rename: a dropped upload
            // never leaves a half-written file under the real name,
            // and replacing keeps the old file until the new one is whole.
            val temp = File(parent, ".filespace-ftp-part-${UUID.randomUUID()}")
            var ok = false
            try {
                BufferedInputStream(data.getInputStream()).use { dataIn ->
                    FileOutputStream(temp, false).use { fileOut ->
                        if (append && target.isFile) {
                            FileInputStream(target).use { it.copyTo(fileOut) }
                        }
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = dataIn.read(buf)
                            if (n < 0) break
                            fileOut.write(buf, 0, n)
                            lastActivityMs = System.currentTimeMillis()
                        }
                    }
                }
                ok = installUpload(temp, target)
            } catch (_: IOException) {
                ok = false
            } finally {
                runCatching { data.close() }
                if (temp.exists()) runCatching { temp.delete() }
            }
            if (ok) {
                onMutated(target.path)
                reply(226, "Transfer complete")
            } else reply(550, "Upload failed — original file kept")
        }

        private fun installUpload(temp: File, target: File): Boolean {
            if (!target.exists()) return temp.renameTo(target)
            val backup = File(target.parentFile, ".filespace-ftp-old-${UUID.randomUUID()}")
            if (!target.renameTo(backup)) return false
            return if (temp.renameTo(target)) {
                runCatching { backup.delete() }
                true
            } else {
                runCatching { backup.renameTo(target) } // roll back
                false
            }
        }
    }
}
