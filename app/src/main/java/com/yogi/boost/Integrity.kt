package com.yogi.boost

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec

/** Root/tamper signals, hardware key attestation, security settings and the app audit. */
object Integrity {

    // ------------------------------------------------------------ root & tamper

    private val SU_PATHS = listOf(
        "/system/bin/su", "/system/xbin/su", "/sbin/su", "/system/su", "/vendor/bin/su", "/su/bin/su",
        "/data/local/xbin/su", "/data/local/bin/su", "/system/sd/xbin/su", "/data/adb/magisk", "/sbin/.magisk",
        "/data/adb/ksu", "/data/adb/ap", "/system/app/Superuser.apk"
    )
    private val ROOT_APPS = listOf(
        "com.topjohnwu.magisk" to "Magisk", "io.github.vvb2060.magisk" to "Magisk (alpha)", "me.weishu.kernelsu" to "KernelSU",
        "me.bmax.apatch" to "APatch", "eu.chainfire.supersu" to "SuperSU", "com.koushikdutta.superuser" to "Superuser",
        "de.robv.android.xposed.installer" to "Xposed", "org.lsposed.manager" to "LSPosed", "com.saurik.substrate" to "Substrate",
        "com.formyhm.hideroot" to "Hide-root tool", "com.devadvance.rootcloak" to "RootCloak"
    )

    fun rootChecks(c: Context): List<Check> {
        val out = ArrayList<Check>()
        val su = SU_PATHS.filter { File(it).exists() }
        out.add(if (su.isEmpty()) Check(Level.OK, "No 'su' root binary found", "Checked ${SU_PATHS.size} usual places")
        else Check(Level.BAD, "Root files found", su.joinToString(", "), "Root lets any app take full control. Remove it if you didn't install it yourself."))
        val apps = ROOT_APPS.filter { (p, _) -> installed(c, p) }
        out.add(if (apps.isEmpty()) Check(Level.OK, "No root or hooking apps installed", "")
        else Check(Level.BAD, "Root / hooking apps installed", apps.joinToString(", ") { it.second }, "Banking and payment apps may refuse to work."))
        val tags = Build.TAGS ?: ""
        out.add(if (tags.contains("test-keys")) Check(Level.WARN, "Firmware signed with test keys", "Build tags: $tags", "This is a custom or unofficial ROM.")
        else Check(Level.OK, "Official release keys", "Build tags: $tags"))
        val debuggable = Sys.prop("ro.debuggable")
        val secure = Sys.prop("ro.secure")
        if (debuggable == "1" || secure == "0") out.add(Check(Level.WARN, "Debug build of Android", "ro.debuggable=$debuggable, ro.secure=$secure", "Normal phones ship non-debuggable builds."))
        val hooked = try { Class.forName("de.robv.android.xposed.XposedBridge"); true } catch (_: Throwable) { false }
        if (hooked) out.add(Check(Level.BAD, "Xposed hooks are active in apps", "", "Hooking frameworks can change how any app behaves."))
        val frida = try { Socket().use { it.connect(InetSocketAddress("127.0.0.1", 27042), 150) }; true } catch (_: Exception) { false }
        if (frida) out.add(Check(Level.BAD, "An instrumentation server (Frida) is running", "Port 27042 is open", "Something is inspecting apps on this phone."))
        val emu = Build.FINGERPRINT.startsWith("generic") || Build.MODEL.contains("Emulator") || Build.HARDWARE.contains("goldfish") ||
            Build.HARDWARE.contains("ranchu") || Sys.prop("ro.kernel.qemu") == "1"
        if (emu) out.add(Check(Level.INFO, "This is an emulator", Build.FINGERPRINT))
        return out
    }

    fun bootChecks(): List<Check> {
        val out = ArrayList<Check>()
        val vbs = Sys.prop("ro.boot.verifiedbootstate")
        val locked = Sys.prop("ro.boot.flash.locked")
        val state = Sys.prop("ro.boot.vbmeta.device_state")
        when (vbs) {
            "green" -> out.add(Check(Level.OK, "Verified boot: GREEN", "The phone booted official, untouched software."))
            "yellow" -> out.add(Check(Level.WARN, "Verified boot: YELLOW", "Booted software signed with a custom key."))
            "orange" -> out.add(Check(Level.BAD, "Verified boot: ORANGE (bootloader unlocked)", "Anyone with the phone can change the system software.",
                "If you didn't unlock it on purpose, have it serviced. Re-locking wipes the phone."))
            "red" -> out.add(Check(Level.BAD, "Verified boot: RED", "Boot verification failed."))
            else -> out.add(Check(Level.INFO, "Verified boot state hidden", "This Android hides the property; see the hardware attestation result instead."))
        }
        if (locked == "0" || state == "unlocked") out.add(Check(Level.BAD, "Bootloader is UNLOCKED", "flash.locked=$locked, device_state=$state"))
        else if (locked == "1" || state == "locked") out.add(Check(Level.OK, "Bootloader is locked", ""))
        val selinux = Sys.readFile("/sys/fs/selinux/enforce")
        when (selinux) {
            "1" -> out.add(Check(Level.OK, "SELinux is enforcing", "Android's app sandbox is fully on."))
            "0" -> out.add(Check(Level.BAD, "SELinux is PERMISSIVE", "The app sandbox is weakened.", "Only custom ROMs do this."))
        }
        return out
    }

    // ------------------------------------------------------------ hardware key attestation

    class Attestation(
        val ok: Boolean, val securityLevel: String, val keymasterVersion: Int, val attestationVersion: Int,
        val deviceLocked: Boolean?, val bootState: String, val osVersion: String, val osPatch: String,
        val vendorPatch: String, val bootPatch: String, val rootIssuer: String, val chainLength: Int,
        val googleRoot: Boolean, val rootKeyHash: String, val error: String = ""
    )

    /**
     * Asks the phone's security chip (TEE or StrongBox) to sign a fresh key and describe the device's boot
     * state. This is the same hardware evidence Play Integrity's "strong" verdict is built on.
     */
    fun attest(): Attestation {
        try {
            val alias = "yogi_boost_attest"
            val challenge = ByteArray(32).also { SecureRandom().nextBytes(it) }
            val kpg = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
            val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setAttestationChallenge(challenge)
                .build()
            kpg.initialize(spec)
            kpg.generateKeyPair()
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            val chain = ks.getCertificateChain(alias)?.map { it as X509Certificate } ?: emptyList()
            ks.deleteEntry(alias)
            if (chain.isEmpty()) return fail("No certificate chain")
            val ext = chain[0].getExtensionValue("1.3.6.1.4.1.11129.2.1.17") ?: return fail("No attestation data (older phone)")
            val desc = Der.parse(Der.parse(ext, 0).value, 0)       // OCTET STRING wrapper → KeyDescription SEQUENCE
            val f = Der.children(desc.value)
            val attVer = Der.int(f[0].value).toInt()
            val secLevel = Der.int(f[1].value).toInt()
            val kmVer = Der.int(f[2].value).toInt()
            val challengeBack = f[4].value
            val sw = Der.children(f[6].value)
            val tee = Der.children(f[7].value)
            val all = tee + sw
            fun tag(n: Int) = all.firstOrNull { it.tagNumber == n }
            var locked: Boolean? = null
            var boot = "unknown"
            tag(704)?.let { rot ->
                val r = Der.children(Der.children(rot.value)[0].value)
                locked = r.getOrNull(1)?.value?.firstOrNull()?.toInt() != 0
                boot = when (r.getOrNull(2)?.let { Der.int(it.value).toInt() }) {
                    0 -> "Verified (green)"
                    1 -> "Self-signed (yellow)"
                    2 -> "Unverified (orange)"
                    3 -> "Failed (red)"
                    else -> "unknown"
                }
            }
            fun intTag(n: Int): Long? = tag(n)?.let { Der.int(Der.children(it.value)[0].value) }
            val osv = intTag(705)?.let { v -> if (v == 0L) "—" else "${v / 10000}.${v / 100 % 100}.${v % 100}" } ?: "—"
            fun patch(v: Long?): String = when {
                v == null -> "—"
                v > 999999 -> "${v / 10000}-${String.format("%02d", v / 100 % 100)}-${String.format("%02d", v % 100)}"
                else -> "${v / 100}-${String.format("%02d", v % 100)}"
            }
            val root = chain.last()
            val rootHash = MessageDigest.getInstance("SHA-256").digest(root.publicKey.encoded).joinToString("") { String.format("%02x", it) }
            val issuer = root.subjectX500Principal.name
            val google = issuer.contains("f92009e853b6b045") || issuer.contains("Google", true) || issuer.contains("Key Attestation CA", true)
            val level = when (secLevel) { 0 -> "Software (weak)"; 1 -> "TEE (secure hardware)"; 2 -> "StrongBox (security chip)"; else -> "Unknown" }
            return Attestation(
                ok = challengeBack.contentEquals(challenge), securityLevel = level, keymasterVersion = kmVer, attestationVersion = attVer,
                deviceLocked = locked, bootState = boot, osVersion = osv, osPatch = patch(intTag(706)), vendorPatch = patch(intTag(718)),
                bootPatch = patch(intTag(719)), rootIssuer = issuer.take(90), chainLength = chain.size, googleRoot = google,
                rootKeyHash = rootHash.take(16)
            )
        } catch (e: Throwable) {
            return fail(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun fail(msg: String) = Attestation(false, "—", 0, 0, null, "unknown", "—", "—", "—", "—", "—", 0, false, "", msg)

    // ------------------------------------------------------------ settings

    fun settingsChecks(c: Context): List<Check> {
        val out = ArrayList<Check>()
        val km = c.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        out.add(if (km.isDeviceSecure) Check(Level.OK, "Screen lock is set", "PIN, pattern, password or biometrics")
        else Check(Level.BAD, "No screen lock!", "Anyone who picks up the phone gets everything.", "Settings → Security → Screen lock."))
        val dpm = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val enc = dpm.storageEncryptionStatus
        out.add(if (enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE || enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER)
            Check(Level.OK, "Storage is encrypted", if (enc == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER) "File-based encryption" else "Full-disk encryption")
        else Check(Level.BAD, "Storage is NOT encrypted", "", "Set a screen lock; most phones then encrypt automatically."))
        val dev = Settings.Global.getInt(c.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        val adb = Settings.Global.getInt(c.contentResolver, Settings.Global.ADB_ENABLED, 0) == 1
        if (adb) out.add(Check(Level.WARN, "USB debugging is ON", "A computer you trust once can control this phone.", "Turn it off in Developer options when you don't need it."))
        else if (dev) out.add(Check(Level.INFO, "Developer options are on", "USB debugging is off, which is fine."))
        else out.add(Check(Level.OK, "Developer options are off", ""))
        val age = Sys.patchAgeDays()
        out.add(when {
            age < 0 -> Check(Level.INFO, "Security patch date unknown", "")
            age <= 60 -> Check(Level.OK, "Security patch is recent", "${Build.VERSION.SECURITY_PATCH} ($age days ago)")
            age <= 180 -> Check(Level.WARN, "Security patch is $age days old", Build.VERSION.SECURITY_PATCH, "Settings → System → Software update.")
            else -> Check(Level.BAD, "Security patch is ${age / 30} months old", Build.VERSION.SECURITY_PATCH,
                "Check for updates. If none come any more, this phone no longer gets security fixes.")
        })
        if (Build.VERSION.SDK_INT < 30) out.add(Check(Level.WARN, "Old Android version (${Build.VERSION.RELEASE})", "Apps and Google stop supporting old versions over time."))
        return out
    }

    // ------------------------------------------------------------ app audit

    class AppRisk(val pkg: String, val name: String, val score: Int, val reasons: List<String>, val sideloaded: Boolean,
                  val targetSdk: Int, val updated: Long, val installer: String)

    @Suppress("DEPRECATION")
    fun installerOf(c: Context, pkg: String): String = try {
        if (Build.VERSION.SDK_INT >= 30) c.packageManager.getInstallSourceInfo(pkg).installingPackageName ?: ""
        else c.packageManager.getInstallerPackageName(pkg) ?: ""
    } catch (_: Exception) { "" }

    fun installed(c: Context, pkg: String): Boolean = try { c.packageManager.getPackageInfo(pkg, 0); true } catch (_: Exception) { false }

    private fun enabledList(c: Context, key: String): Set<String> =
        (Settings.Secure.getString(c.contentResolver, key) ?: "").split(':').filter { it.isNotEmpty() }.map { it.substringBefore('/') }.toSet()

    private fun overlay(c: Context, ai: ApplicationInfo): Boolean = try {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        ops.checkOpNoThrow(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, ai.uid, ai.packageName) == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    private val STORES = setOf("com.android.vending", "com.sec.android.app.samsungapps", "com.huawei.appmarket", "com.xiaomi.market",
        "com.heytap.market", "com.oppo.market", "com.bbk.appstore", "com.amazon.venezia", "com.google.android.packageinstaller.store")

    /** Every user-installed app with a risk score and the reasons. */
    @Suppress("DEPRECATION")
    fun audit(c: Context): List<AppRisk> {
        val pm = c.packageManager
        val a11y = enabledList(c, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val listeners = enabledList(c, "enabled_notification_listeners")
        val dpm = c.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val admins = dpm.activeAdmins?.map { it.packageName }?.toSet() ?: emptySet()
        val pkgs: List<PackageInfo> = pm.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        val out = ArrayList<AppRisk>()
        for (p in pkgs) {
            val ai = p.applicationInfo ?: continue
            if (ai.flags and ApplicationInfo.FLAG_SYSTEM != 0) continue
            if (p.packageName == c.packageName) continue
            val reasons = ArrayList<String>()
            var score = 0
            val inst = installerOf(c, p.packageName)
            val side = inst !in STORES
            if (side) { score += 15; reasons.add("Not installed from an app store") }
            if (p.packageName in a11y) { score += 35; reasons.add("Accessibility access: can read the screen and tap for you") }
            if (p.packageName in admins) { score += 25; reasons.add("Device admin: hard to uninstall, can lock/wipe") }
            if (p.packageName in listeners) { score += 20; reasons.add("Reads all your notifications (and OTP codes)") }
            if (overlay(c, ai)) { score += 10; reasons.add("Can draw over other apps") }
            val granted = p.requestedPermissions?.filterIndexed { i, _ ->
                (p.requestedPermissionsFlags?.getOrNull(i) ?: 0) and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            } ?: emptyList()
            val sens = mapOf(
                "android.permission.READ_SMS" to "Reads SMS", "android.permission.RECEIVE_SMS" to "Receives SMS",
                "android.permission.READ_CALL_LOG" to "Reads call log", "android.permission.RECORD_AUDIO" to "Microphone",
                "android.permission.CAMERA" to "Camera", "android.permission.ACCESS_FINE_LOCATION" to "Precise location",
                "android.permission.ACCESS_BACKGROUND_LOCATION" to "Location in background", "android.permission.READ_CONTACTS" to "Contacts",
                "android.permission.REQUEST_INSTALL_PACKAGES" to "Can install other apps", "android.permission.MANAGE_EXTERNAL_STORAGE" to "All files"
            )
            val g = granted.mapNotNull { sens[it] }
            score += g.size * 4
            if (g.isNotEmpty()) reasons.add("Allowed: " + g.joinToString(", "))
            if (ai.targetSdkVersion < 28) { score += 15; reasons.add("Built for an old Android (target ${ai.targetSdkVersion}): skips modern privacy rules") }
            out.add(AppRisk(p.packageName, pm.getApplicationLabel(ai).toString(), score.coerceAtMost(100), reasons, side,
                ai.targetSdkVersion, p.lastUpdateTime, inst))
        }
        return out.sortedByDescending { it.score }
    }
}

/** A tiny DER (ASN.1) reader, enough for the attestation extension. */
object Der {
    class Tlv(val tagClass: Int, val constructed: Boolean, val tagNumber: Int, val value: ByteArray, val end: Int)

    fun parse(b: ByteArray, start: Int): Tlv {
        var i = start
        val first = b[i++].toInt() and 0xff
        val cls = first shr 6
        val cons = first and 0x20 != 0
        var num = first and 0x1f
        if (num == 0x1f) {
            num = 0
            while (true) {
                val x = b[i++].toInt() and 0xff
                num = (num shl 7) or (x and 0x7f)
                if (x and 0x80 == 0) break
            }
        }
        var len = b[i++].toInt() and 0xff
        if (len and 0x80 != 0) {
            val n = len and 0x7f
            len = 0
            repeat(n) { len = (len shl 8) or (b[i++].toInt() and 0xff) }
        }
        return Tlv(cls, cons, num, b.copyOfRange(i, i + len), i + len)
    }

    fun children(b: ByteArray): List<Tlv> {
        val out = ArrayList<Tlv>()
        var i = 0
        while (i < b.size) {
            val t = parse(b, i)
            out.add(t)
            i = t.end
        }
        return out
    }

    /** Signed big-endian integer (also used for ENUMERATED). */
    fun int(v: ByteArray): Long {
        if (v.isEmpty()) return 0
        var r: Long = if (v[0] < 0) -1 else 0
        for (x in v) r = (r shl 8) or (x.toLong() and 0xff)
        return r
    }
}
