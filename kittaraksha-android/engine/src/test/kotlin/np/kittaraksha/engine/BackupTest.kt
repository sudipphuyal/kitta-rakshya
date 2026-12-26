package np.kittaraksha.engine
import kotlin.test.*
class BackupTest {
    private val pw = "correct horse 9".toCharArray(); private fun enc(s: String) = BackupCrypto.encrypt(s, pw, 2000)
    @Test fun roundTrip() { val s = "{\"x\":\"कित्ता रक्षा\"}"; assertEquals(s, BackupCrypto.decrypt(enc(s), pw)); assertFalse(enc(s).contentEquals(enc(s))) }
    @Test fun fullStrength() = assertEquals("a", BackupCrypto.decrypt(BackupCrypto.encrypt("a", pw), pw))
    @Test fun rejectsDamage() { val e = enc("secret"); assertFailsWith<BackupException> { BackupCrypto.decrypt(e, "wrong password".toCharArray()) }
        for (i in listOf(0, 6, 12, 30, 40, e.size - 1)) assertFailsWith<BackupException>("byte $i") { BackupCrypto.decrypt(e.copyOf().also { it[i] = (it[i] + 1).toByte() }, pw) }
        for (n in listOf(0, 10, 50, e.size - 1)) assertFailsWith<BackupException> { BackupCrypto.decrypt(e.copyOf(n), pw) }; assertFailsWith<BackupException> { BackupCrypto.encrypt("a", "short".toCharArray()) } }
}
