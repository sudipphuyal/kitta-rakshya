package np.kittaraksha.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupException(m: String) : Exception(m)

/** AES-256-GCM with a key derived from the user's password. The password is never stored, so it cannot be recovered. */
object BackupCrypto {
    private val MAGIC = "KRBK1".toByteArray(); const val ITERATIONS = 600_000; const val MIN_PASSWORD = 10
    private const val HEADER = 5 + 4 + 16 + 12
    private fun key(pw: CharArray, salt: ByteArray, it: Int): SecretKeySpec { val s = PBEKeySpec(pw, salt, it, 256)
        try { return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(s).encoded, "AES") } finally { s.clearPassword() } }

    fun encrypt(plain: String, password: CharArray, iterations: Int = ITERATIONS): ByteArray {
        if (password.size < MIN_PASSWORD) throw BackupException("Use a password of at least $MIN_PASSWORD characters.")
        val r = SecureRandom(); val salt = ByteArray(16).also(r::nextBytes); val iv = ByteArray(12).also(r::nextBytes)
        val head = MAGIC + java.nio.ByteBuffer.allocate(4).putInt(iterations).array() + salt + iv
        val zip = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(plain.toByteArray()) } }.toByteArray()
        val c = Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE, key(password, salt, iterations), GCMParameterSpec(128, iv)); c.updateAAD(head)
        return head + c.doFinal(zip)
    }

    /** Any altered, truncated or wrong-password file is rejected before a single record is read. */
    fun decrypt(data: ByteArray, password: CharArray): String {
        if (data.size < HEADER + 16 || !MessageDigest.isEqual(data.copyOf(5), MAGIC)) throw BackupException("This is not a KittaRaksha backup file.")
        val it = java.nio.ByteBuffer.wrap(data, 5, 4).int; if (it !in 1_000..5_000_000) throw BackupException("The backup file is damaged.")
        val head = data.copyOf(HEADER); val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, head.copyOfRange(9, 25), it), GCMParameterSpec(128, head.copyOfRange(25, 37))); c.updateAAD(head)
        val zip = try { c.doFinal(data, HEADER, data.size - HEADER) } catch (e: AEADBadTagException) { throw BackupException("Wrong password, or the backup file is damaged.") }
        return GZIPInputStream(ByteArrayInputStream(zip)).use { g -> String(g.readBytes()) }
    }
}
