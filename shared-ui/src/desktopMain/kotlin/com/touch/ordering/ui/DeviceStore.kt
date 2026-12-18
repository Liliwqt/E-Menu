package com.touch.ordering.ui

import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.StandardOpenOption.*
import java.nio.file.attribute.*
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*

/** Private per-OS-user profile. The lock covers both identity and the single order slot. */
internal class DeviceStore(private val home: Path) : CounterStorage, Closeable {
    private val state = home.resolve("device.bin")
    private val lock: FileChannel
    private val key: SecretKeySpec
    private val random = SecureRandom()
    var uid: String? = null
        private set
    var refreshToken: String? = null
        private set
    var pending: String? = null
        private set

    init {
        Files.createDirectories(home)
        check(!Files.isSymbolicLink(home))
        val acl = Files.getFileAttributeView(home, AclFileAttributeView::class.java)
        if (acl == null) Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwx------"))
        else acl.acl = listOf(AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(acl.owner)
            .setPermissions(*AclEntryPermission.entries.toTypedArray())
            .setFlags(AclEntryFlag.FILE_INHERIT, AclEntryFlag.DIRECTORY_INHERIT).build())
        lock = FileChannel.open(home.resolve("device.lock"), CREATE, WRITE, LinkOption.NOFOLLOW_LINKS)
        try {
            checkNotNull(lock.tryLock())
            val secret = home.resolve("device.key")
            if (Files.notExists(secret)) {
                check(Files.notExists(state))
                writeAtomic(secret, ByteArray(32).also(random::nextBytes))
            }
            key = SecretKeySpec(Files.readAllBytes(secret).also { check(it.size == 32) }, "AES")
            if (!Files.notExists(state)) {
                val bytes = Files.readAllBytes(state)
                val decoded = cipher(Cipher.DECRYPT_MODE, bytes.copyOf(12)).doFinal(bytes, 12, bytes.size - 12)
                val record = Json.parseToJsonElement(decoded.decodeToString()).jsonObject
                uid = record.getValue("uid").jsonPrimitive.content.also { check(it.isNotBlank()) }
                refreshToken = record.getValue("refresh").jsonPrimitive.content.also { check(it.isNotBlank()) }
                pending = record["order"]?.jsonPrimitive?.content
            }
        } catch (e: Exception) {
            lock.close()
            throw e
        }
    }

    private fun cipher(mode: Int, nonce: ByteArray) = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(mode, key, GCMParameterSpec(128, nonce))
    }

    private fun writeAtomic(path: Path, data: ByteArray) {
        val tmp = Files.createTempFile(home, "save-", ".tmp")
        FileChannel.open(tmp, WRITE).use { channel ->
            val buffer = ByteBuffer.wrap(data)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
        Files.move(tmp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        if (home.fileSystem.supportedFileAttributeViews().contains("posix")) {
            FileChannel.open(home, READ).use { it.force(true) }
        }
    }

    private fun persist(id: String, refresh: String, body: String?) {
        check(lock.isOpen && (uid == null || uid == id))
        val record = buildJsonObject {
            put("uid", id)
            put("refresh", refresh)
            if (body != null) put("order", body)
        }
        val nonce = ByteArray(12).also(random::nextBytes)
        val bytes = cipher(Cipher.ENCRYPT_MODE, nonce).doFinal(record.toString().encodeToByteArray())
        writeAtomic(state, nonce + bytes)
        uid = id
        refreshToken = refresh
        pending = body
    }

    @Synchronized fun remember(token: DeviceToken) = persist(token.uid, token.refreshToken, pending)
    @Synchronized override fun save(body: String) = pending == null && replace(body)
    @Synchronized override fun discard(body: String) = pending == body && replace(null)
    private fun replace(body: String?) = runCatching { persist(uid!!, refreshToken!!, body) }.isSuccess
    @Synchronized override fun close() = lock.close()
}
