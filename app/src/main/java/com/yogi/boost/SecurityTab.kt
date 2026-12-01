package com.yogi.boost

import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.LinearLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Device integrity, hardware attestation, security settings and the app risk audit. */
class SecurityTab(private val a: MainActivity) {

    fun build(): View {
        val (sv, col) = a.page()
        col.addView(a.header("Security", "Integrity, tampering and risky apps"))

        // integrity verdict (local)
        val verdict = a.card(C.CARD2)
        verdict.addView(a.label("Checking integrity…", 15f, C.SUB))
        col.addView(verdict)
        val att = a.vbox()
        col.addView(att)
        val checks = a.vbox()
        col.addView(checks)
        Work.bg {
            val at = Integrity.attest()
            val boot = Integrity.bootChecks()
            val root = Integrity.rootChecks(a)
            val set = Integrity.settingsChecks(a)
            Work.ui {
                if (a.current != 3) return@ui
                fillVerdict(verdict, at, boot + root)
                att.addView(attCard(at))
                checks.addView(a.section("BOOT & TAMPERING"))
                for (c in boot + root) checks.addView(a.checkCard(c))
                checks.addView(a.section("SECURITY SETTINGS"))
                for (c in set) checks.addView(a.checkCard(c))
            }
        }

        // Play Integrity / Play Protect
        val pi = a.card()
        pi.addView(a.label("🟢 Play Integrity & Play Protect", 15f, C.ACCENT, true))
        pi.addView(a.label(
            "Google's Play Integrity verdict can only be decoded by Google's servers, so no offline app can show it truthfully. " +
                "Yogi Boost shows the same underlying evidence instead: the hardware attestation above (what 'strong integrity' is built on), " +
                "the bootloader and verified-boot state, and root/hook detection.", 13f, C.SUB))
        val pr = a.hbox()
        pr.addView(a.pill("Open Play Protect", C.KEY_OP) {
            val i = Intent("com.google.android.gms.settings.VERIFY_APPS_SETTINGS")
            try { a.startActivity(i) } catch (_: Exception) { a.open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.google.android.gms"))) }
        }.lin(0, WRAP, 1f, r = a.dp(6)))
        pr.addView(a.pill("Official verdict app", C.KEY_OP) {
            a.open(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=gr.nikolasspyr.integritycheck")))
        }.lin(0, WRAP, 1f))
        pi.addView(pr.lin(t = a.dp(8)))
        col.addView(pi)

        // app audit
        col.addView(a.section("APP RISK AUDIT"))
        val audit = a.vbox()
        audit.addView(a.pill("🔍 Audit my apps") {
            audit.removeAllViews()
            audit.addView(a.note("Looking at every app…"))
            Work.bg {
                val list = try { Integrity.audit(a) } catch (e: Exception) { emptyList() }
                Work.ui { if (a.current == 3) showAudit(audit, list) }
            }
        }.lin(l = a.dp(16), r = a.dp(16)))
        col.addView(audit)
        return sv
    }

    private fun fillVerdict(card: LinearLayout, at: Integrity.Attestation, checks: List<Check>) {
        card.removeAllViews()
        val bad = checks.count { it.level == Level.BAD } + (if (at.deviceLocked == false) 1 else 0) +
            (if (at.error.isEmpty() && at.bootState.startsWith("Unverified")) 1 else 0)
        val warn = checks.count { it.level == Level.WARN }
        val strong = at.error.isEmpty() && at.ok && (at.securityLevel.startsWith("TEE") || at.securityLevel.startsWith("StrongBox"))
        val (title, color, sub) = when {
            bad > 0 -> Triple("❌ Integrity: FAILED", C.RED, "This phone is rooted, unlocked or modified. Banking and payment apps may refuse to run, and malware has an easier time.")
            warn > 0 -> Triple("⚠️ Integrity: BASIC", C.GOLD, "Nothing tampered, but something is unusual (debug or custom build).")
            strong && at.deviceLocked == true && at.bootState.startsWith("Verified") -> Triple("✅ Integrity: STRONG", C.GREEN, "Locked bootloader, verified boot, hardware-backed keys. This is what banks want to see.")
            else -> Triple("✅ Integrity: DEVICE", C.GREEN, "No signs of root or tampering.")
        }
        card.addView(a.label(title, 22f, color, true))
        card.addView(a.label(sub, 13f, C.SUB))
    }

    private fun attCard(at: Integrity.Attestation): View {
        if (at.error.isNotEmpty()) return a.infoCard("Hardware attestation", listOf("Result" to "Not available: ${at.error}"), "🔐")
        return a.infoCard("Hardware attestation (security chip)", listOf(
            "Key security level" to at.securityLevel,
            "Bootloader locked" to when (at.deviceLocked) { true -> "Yes ✅"; false -> "NO ❌"; else -> "?" },
            "Verified boot" to at.bootState,
            "OS version (chip)" to at.osVersion,
            "OS patch (chip)" to at.osPatch,
            "Vendor patch" to at.vendorPatch,
            "Boot patch" to at.bootPatch,
            "Keymaster / KeyMint" to "v${at.keymasterVersion} (attestation v${at.attestationVersion})",
            "Fresh challenge echoed" to if (at.ok) "Yes ✅" else "No ❌",
            "Certificate chain" to "${at.chainLength} certificates",
            "Root of chain" to (if (at.googleRoot) "Google hardware root ✅" else "Unknown root") + "\n${at.rootIssuer}",
            "Root key (SHA-256)" to at.rootKeyHash + "…"
        ), "🔐")
    }

    private fun showAudit(box: LinearLayout, list: List<Integrity.AppRisk>) {
        box.removeAllViews()
        if (list.isEmpty()) { box.addView(a.note("No user apps found (or the list is hidden).")); return }
        val high = list.count { it.score >= 50 }
        val side = list.count { it.sideloaded }
        box.addView(a.infoCard("Summary", listOf(
            "Apps checked" to list.size.toString(),
            "High risk (50+)" to high.toString(),
            "Not from an app store" to side.toString(),
            "With accessibility access" to list.count { r -> r.reasons.any { it.startsWith("Accessibility") } }.toString(),
            "Reading notifications" to list.count { r -> r.reasons.any { it.startsWith("Reads all") } }.toString()
        ), "📋"))
        val f = SimpleDateFormat("d MMM yyyy", Locale.US)
        for (r in list.take(40)) {
            val c = a.card(if (r.score >= 50) 0x33FF8A8A else if (r.score >= 25) 0x22FFD27F else C.CARD)
            val top = a.hbox()
            top.addView(a.label(r.name, 15f, C.TEXT, true).lin(0, WRAP, 1f))
            top.addView(a.label("${r.score}", 15f, when { r.score >= 50 -> C.RED; r.score >= 25 -> C.GOLD; else -> C.GREEN }, true))
            c.addView(top)
            c.addView(a.label("${r.pkg} · updated ${f.format(Date(r.updated))}" + if (r.installer.isNotEmpty()) " · from ${r.installer}" else "", 11f, C.SUB))
            for (why in r.reasons) c.addView(a.label("• $why", 12f, C.TEXT))
            c.setOnClickListener { a.openAppSettings(r.pkg) }
            box.addView(c)
        }
        box.addView(a.note("Tap an app to open its settings (permissions, uninstall). A high score isn't proof of malware, just power: keep only apps you trust."))
    }
}
