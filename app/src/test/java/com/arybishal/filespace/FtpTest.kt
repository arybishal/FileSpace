package com.arybishal.filespace

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.Socket

/** v0.1.8 FTP: containment, auth, parsing + loopback wire protocol.
 *  Destructive cases only inside JUnit TemporaryFolder. */
class FtpTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun pathContainment() {
        val root = tmp.newFolder("root")
        File(root, "sub").mkdir()
        File(root, "sub/a.txt").writeText("hi")
        val outside = tmp.newFile("secret.txt")
        assertEquals(root.canonicalFile, resolveFtpPath(root, "/", "/"))
        assertEquals(File(root, "sub/a.txt").canonicalFile,
            resolveFtpPath(root, "/sub", "a.txt"))
        // ".." clamps inside the virtual tree, never escapes.
        assertEquals(root.canonicalFile, resolveFtpPath(root, "/sub", "../.."))
        assertEquals(File(root, "etc").canonicalFile, resolveFtpPath(root, "/", "../../etc"))
        // Absolute path outside root is treated as virtual, not real.
        val abs = resolveFtpPath(root, "/", outside.absolutePath)
        assertTrue(abs == null || abs.path.startsWith(root.canonicalPath))
        // New file in existing folder ok; in missing folder still
        // resolves inside root (mkdir/stor then fail honestly).
        assertEquals(File(root, "sub/new.txt").canonicalFile,
            resolveFtpPath(root, "/sub", "new.txt"))
    }

    @Test fun symlinkEscapeRefused() {
        val root = tmp.newFolder("root2")
        val outside = tmp.newFolder("outside")
        File(outside, "secret.txt").writeText("x")
        val link = File(root, "link")
        val created = runCatching {
            java.nio.file.Files.createSymbolicLink(link.toPath(), outside.toPath())
        }.isSuccess
        if (!created) return // filesystem without symlinks: nothing to prove
        assertNull(resolveFtpPath(root, "/", "/link/secret.txt"))
        assertNull(resolveFtpPath(root, "/link", "secret.txt"))
    }

    @Test fun commandParsing() {
        assertEquals("RETR" to "some file.txt", parseFtpCommand("RETR some file.txt"))
        assertEquals("LIST" to "-a", parseFtpCommand("list -a"))
        assertEquals("QUIT" to "", parseFtpCommand("QUIT"))
        assertEquals("PWD" to "", parseFtpCommand("pwd\r\n"))
    }

    @Test fun authRules() {
        val generated = FtpConfig(username = "filespace")
        assertTrue(ftpCredentialsOk(generated, "filespace", "abc123", "abc123"))
        assertFalse(ftpCredentialsOk(generated, "filespace", "wrong", "abc123"))
        assertFalse(ftpCredentialsOk(generated, "anonymous", "abc123", "abc123"))
        assertFalse(ftpCredentialsOk(generated, "ftp", "abc123", "abc123"))
        assertFalse(ftpCredentialsOk(generated, "filespace", "", "abc123"))
        assertFalse(ftpCredentialsOk(generated, null, "abc123", "abc123"))
        val salt = newFtpSalt()
        val userSet = FtpConfig(username = "me", passwordSalt = salt,
            passwordHash = ftpPasswordHash(salt, "hunter2"))
        assertTrue(ftpCredentialsOk(userSet, "me", "hunter2", null))
        assertFalse(ftpCredentialsOk(userSet, "me", "hunter3", null))
        assertFalse(ftpCredentialsOk(userSet, "anonymous", "hunter2", null))
    }

    @Test fun configValidationAndPasswordGen() {
        assertNull(ftpConfigError(2121, "filespace"))
        assertNotNull(ftpConfigError(21, "filespace"))
        assertNotNull(ftpConfigError(70000, "filespace"))
        assertNotNull(ftpConfigError(2121, "anonymous"))
        assertNotNull(ftpConfigError(2121, "has space"))
        assertNotNull(ftpConfigError(2121, ""))
        val pw = generateFtpPassword()
        assertEquals(10, pw.length)
        assertTrue(pw.all { it.isLetterOrDigit() })
    }

    private class Client(port: Int) {
        val socket = Socket("127.0.0.1", port)
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), "UTF-8"))
        val writer = socket.getOutputStream()
        init { socket.soTimeout = 10_000 }
        fun readReply(): String {
            var line = reader.readLine() ?: return ""
            // Multi-line: "211-..." until "211 ..."
            if (line.length > 3 && line[3] == '-') {
                val code = line.substring(0, 3)
                while (true) {
                    val next = reader.readLine() ?: break
                    line = next
                    if (next.startsWith("$code ")) break
                }
            }
            return line
        }
        fun cmd(command: String): String {
            writer.write("$command\r\n".toByteArray(Charsets.UTF_8)); writer.flush()
            return readReply()
        }
        fun pasvData(): Socket {
            val reply = cmd("PASV")
            assertTrue(reply, reply.startsWith("227"))
            val nums = reply.substringAfter('(').substringBefore(')')
                .split(',').map { it.trim().toInt() }
            return Socket("127.0.0.1", nums[4] * 256 + nums[5])
                .apply { soTimeout = 10_000 }
        }
        fun login(user: String, pass: String): String {
            cmd("USER $user")
            return cmd("PASS $pass")
        }
        fun close() = runCatching { socket.close() }
    }

    @Test fun loopbackProtocol() {
        val root = tmp.newFolder("ftproot")
        File(root, "hello.txt").writeText("hello ftp")
        File(root, "docs").mkdir()
        val server = FtpServer(
            FtpConfig(port = 0, username = "filespace"),
            root, generatedPassword = "testpass")
        server.start()
        try {
            val c = Client(server.boundPort)
            val greeting = c.readReply()
            // Some sandboxes intercept direct TCP even on loopback;
            // the wire test then cannot run there (it runs on device/CI).
            org.junit.Assume.assumeTrue(
                "loopback TCP intercepted in this environment: $greeting",
                greeting.startsWith("220"))
            // Unauthenticated + anonymous + wrong password refused.
            assertTrue(c.cmd("LIST").startsWith("530"))
            assertTrue(c.login("anonymous", "testpass").startsWith("530"))
            assertTrue(c.login("filespace", "wrong").startsWith("530"))
            assertTrue(c.login("filespace", "testpass").startsWith("230"))
            assertTrue(c.cmd("PWD").contains("\"/\""))
            assertTrue(c.cmd("CWD docs").startsWith("250"))
            assertTrue(c.cmd("CDUP").startsWith("250"))
            assertTrue(c.cmd("CWD ..").startsWith("250")) // clamps at root
            assertTrue(c.cmd("PWD").contains("\"/\""))
            assertTrue(c.cmd("SIZE hello.txt").contains("9"))
            // LIST over passive data
            var data = c.pasvData()
            assertTrue(c.cmd("LIST").startsWith("150"))
            val listing = data.getInputStream().readBytes().toString(Charsets.UTF_8)
            data.close()
            assertTrue(c.readReply().startsWith("226"))
            assertTrue(listing.contains("hello.txt"))
            assertTrue(listing.contains("docs"))
            // RETR
            data = c.pasvData()
            assertTrue(c.cmd("RETR hello.txt").startsWith("150"))
            assertEquals("hello ftp",
                data.getInputStream().readBytes().toString(Charsets.UTF_8))
            data.close()
            assertTrue(c.readReply().startsWith("226"))
            // STOR new + replace existing (temp+rename, no partials left)
            data = c.pasvData()
            assertTrue(c.cmd("STOR up.txt").startsWith("150"))
            data.getOutputStream().write("uploaded".toByteArray()); data.close()
            assertTrue(c.readReply().startsWith("226"))
            assertEquals("uploaded", File(root, "up.txt").readText())
            data = c.pasvData()
            assertTrue(c.cmd("STOR hello.txt").startsWith("150"))
            data.getOutputStream().write("replaced".toByteArray()); data.close()
            assertTrue(c.readReply().startsWith("226"))
            assertEquals("replaced", File(root, "hello.txt").readText())
            assertTrue(root.list()!!.none { it.startsWith(".filespace-ftp") })
            // Traversal upload cannot escape root
            data = c.pasvData()
            val storReply = c.cmd("STOR ../../evil.txt")
            if (storReply.startsWith("150")) {
                data.getOutputStream().write("x".toByteArray()); data.close()
                c.readReply()
            } else data.close()
            assertFalse(File(tmp.root, "evil.txt").exists())
            // MKD / RNFR+RNTO / DELE / RMD
            assertTrue(c.cmd("MKD newdir").startsWith("257"))
            assertTrue(File(root, "newdir").isDirectory)
            assertTrue(c.cmd("RNFR up.txt").startsWith("350"))
            assertTrue(c.cmd("RNTO renamed.txt").startsWith("250"))
            assertTrue(File(root, "renamed.txt").exists())
            assertTrue(c.cmd("DELE renamed.txt").startsWith("250"))
            assertFalse(File(root, "renamed.txt").exists())
            assertTrue(c.cmd("RMD newdir").startsWith("250"))
            assertTrue(c.cmd("QUIT").startsWith("221"))
            c.close()
        } finally {
            server.stop()
        }
        assertFalse(server.isRunning)
    }

    @Test fun readOnlyRefusesWrites() {
        val root = tmp.newFolder("readonly")
        File(root, "a.txt").writeText("a")
        val server = FtpServer(
            FtpConfig(port = 0, username = "filespace", readOnly = true),
            root, generatedPassword = "pw123456")
        server.start()
        try {
            val c = Client(server.boundPort)
            val greeting = c.readReply()
            org.junit.Assume.assumeTrue(
                "loopback TCP intercepted in this environment: $greeting",
                greeting.startsWith("220"))
            assertTrue(c.login("filespace", "pw123456").startsWith("230"))
            assertTrue(c.cmd("DELE a.txt").startsWith("550"))
            assertTrue(c.cmd("MKD x").startsWith("550"))
            assertTrue(File(root, "a.txt").exists())
            c.close()
        } finally {
            server.stop()
        }
    }
}
