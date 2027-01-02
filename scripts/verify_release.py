#!/usr/bin/env python3
"""Verify VortexGram release invariants (20 locales, punctuation, stop-words, bundle format)."""
import argparse
import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REQUIRED_LOCALES = [
    "en", "ru", "uk", "es", "pt", "de", "fr", "it", "pl", "tr",
    "ar", "fa", "hi", "zh", "ja", "ko", "id", "vi", "nl", "sw",
]
BANNED_CHARS = ["\u2014", "\u2013"]
BANNED_WORDS_RE = re.compile(r"(?i)(пилюл|(?<![a-z])pill(?![a-z]))")


def read_version() -> str:
    gp = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    for line in gp.splitlines():
        if line.strip().startswith("version"):
            return line.split("=", 1)[1].strip()
    return ""


def check_text_hygiene(path: Path, errors: list[str]):
    if not path.exists():
        return
    txt = path.read_text(encoding="utf-8", errors="ignore")
    for ch in BANNED_CHARS:
        if ch in txt:
            errors.append(f"{path.relative_to(ROOT)}: contains banned dash U+{ord(ch):04X}")
    if BANNED_WORDS_RE.search(txt):
        errors.append(f"{path.relative_to(ROOT)}: contains banned stop-word")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--dev", action="store_true", help="Soft dev-branch check")
    args = parser.parse_args()

    errors: list[str] = []
    version = read_version()
    if not version:
        errors.append("gradle.properties: missing version")

    if not args.dev and "-test" in version:
        errors.append(f"Release build cannot have -test version: {version}")

    # Check 20 locales in VortexGramLocales.java
    loc_file = ROOT / "extensions/extension/src/main/java/dev/vortexnode/vortexgram/extension/VortexGramLocales.java"
    if not loc_file.exists():
        errors.append("Missing VortexGramLocales.java")
    else:
        loc_txt = loc_file.read_text(encoding="utf-8")
        for code in REQUIRED_LOCALES:
            if f'case "{code}":' not in loc_txt:
                errors.append(f"VortexGramLocales.java: missing locale '{code}'")
        check_text_hygiene(loc_file, errors)

    # Check patches-bundle.json
    bundle_file = ROOT / "patches-bundle.json"
    if bundle_file.exists():
        try:
            data = json.loads(bundle_file.read_text(encoding="utf-8"))
            created_at = data.get("created_at", "")
            if created_at.endswith("Z"):
                errors.append("patches-bundle.json: created_at must NOT end with 'Z'")
            if not re.match(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}$", created_at):
                errors.append(f"patches-bundle.json: invalid created_at format '{created_at}'")
        except Exception as exc:
            errors.append(f"patches-bundle.json: invalid JSON ({exc})")
        check_text_hygiene(bundle_file, errors)

    for doc in [ROOT / "README.md", ROOT / "README.ru.md"]:
        check_text_hygiene(doc, errors)

    # === Automated Safety Gate (catches R8 / javac / locale / pref regressions before CI) ===
    ext_dir = ROOT / "extensions/extension/src/main/java/dev/vortexnode/vortexgram/extension"
    patches_dir = ROOT / "patches/src/main/kotlin/dev/vortexnode/vortexgram/patches"

    if ext_dir.exists():
        # 1. Catch 2-arg VortexGramLogManager.e(...) calls (requires 3 args: Context, String, Throwable)
        # 2. Catch forbidden AndroidX imports in extension module (extension only compiles against Android SDK)
        prefs_txt = (ext_dir / "VortexGramPrefs.java").read_text(encoding="utf-8") if (ext_dir / "VortexGramPrefs.java").exists() else ""
        loc_txt_all = (ext_dir / "VortexGramLocales.java").read_text(encoding="utf-8") if (ext_dir / "VortexGramLocales.java").exists() else ""

        for jfile in sorted(ext_dir.glob("*.java")):
            jtxt = jfile.read_text(encoding="utf-8")
            for lineno, line in enumerate(jtxt.splitlines(), 1):
                if re.match(r'^\s*import\s+androidx\.', line):
                    errors.append(f"{jfile.name}:{lineno}: AndroidX import not available in extension classpath: {line.strip()}")
                m = re.search(r'VortexGramLogManager\.e\(([^;]+)\);', line)
                if m:
                    arg_str = m.group(1)
                    in_q = False
                    commas = 0
                    for ch in arg_str:
                        if ch == '"':
                            in_q = not in_q
                        elif ch == ',' and not in_q:
                            commas += 1
                    if commas < 2:
                        errors.append(f"{jfile.name}:{lineno}: VortexGramLogManager.e() requires 3 args (Context, String, Throwable)")
            # 3. Verify every VortexGramPrefs.<method>(...) call exists in VortexGramPrefs.java
            if prefs_txt and jfile.name != "VortexGramPrefs.java":
                for pm in set(re.findall(r'VortexGramPrefs\.([a-zA-Z0-9_]+)\(', jtxt)):
                    if f" {pm}(" not in prefs_txt:
                        errors.append(f"{jfile.name}: missing VortexGramPrefs.{pm}()")
            # 4. Verify every VortexGramLocales.t(..., "key") in new extension files exists in all 20 locales
            if loc_txt_all and jfile.name == "VortexGramChatList.java":
                for lk in set(re.findall(r'VortexGramLocales\.t\([^,]+,\s*"([^"]+)"\)', jtxt)):
                    cnt = loc_txt_all.count(f'"{lk}",')
                    if cnt < 20:
                        errors.append(f"{jfile.name}: locale key '{lk}' found in only {cnt}/20 locales")

    if patches_dir.exists() and ext_dir.exists():
        # 5. Forbid 4-bit invoke-static {p0...} and verify every smali->Java helper call exists
        cl_patch = patches_dir / "ChatListAndFoldersProPatch.kt"
        cl_java = ext_dir / "VortexGramChatList.java"
        if cl_patch.exists() and cl_java.exists():
            kt_txt = cl_patch.read_text(encoding="utf-8")
            java_txt = cl_java.read_text(encoding="utf-8")
            for lineno, line in enumerate(kt_txt.splitlines(), 1):
                if re.search(r'invoke-static\s+\{[^}]*\bp[0-9]', line):
                    errors.append(f"{cl_patch.name}:{lineno}: use invoke-static/range instead of 4-bit invoke-static with p0+")
            for mname in set(re.findall(r'\$CHAT_LIST_HELPER_CLASS->([a-zA-Z0-9_]+)\(', kt_txt)):
                if not re.search(rf'public static \S+ {mname}\(', java_txt):
                    errors.append(f"{cl_patch.name}: smali calls missing VortexGramChatList.{mname}()")
            # 6. Forbid unstyled AlertDialog.Builder inside VortexGramChatList.java (must use native ItemOptions)
            if "AlertDialog.Builder" in java_txt:
                errors.append("VortexGramChatList.java: forbidden unstyled AlertDialog.Builder (use native ItemOptions)")
            # 7. Verify mtMeta / dlgMeta pipe-separated field counts match between Kotlin patch and Java parser
            m_mt = re.search(r'val mtMeta = "([^"]+)"', kt_txt)
            m_dlg = re.search(r'val dlgMeta = "([^"]+)"', kt_txt)
            if m_mt and len(m_mt.group(1).split("|")) < 10:
                errors.append(f"{cl_patch.name}: mtMeta expected >=10 fields")
            if m_dlg and len(m_dlg.group(1).split("|")) < 14:
                errors.append(f"{cl_patch.name}: dlgMeta expected >=14 fields")
            m_fld = re.search(r'val foldersMeta = "([^"]+)"', kt_txt)
            if not m_fld or len(m_fld.group(1).split("|")) < 11:
                errors.append(f"{cl_patch.name}: foldersMeta expected >=11 pipe-separated fields")
            if "private static String getFoldersMeta()" not in java_txt:
                errors.append("VortexGramChatList.java: missing private static String getFoldersMeta()")
            for req_m in (
                "shouldSkipAllChatsTab",
                "formatFolderTabTitle",
                "overrideTabCounter",
                "onBeforeUpdateFilterTabs",
                "onLocalFolderOrderChanged",
                "filterFoldersForLongTap",
                "handleFolderBackPressed",
                "probeFolderBackPressed",
                "tintUnmutedTabCounter",
            ):
                if f"public static " not in java_txt or not re.search(rf"public static \S+ {req_m}\(", java_txt):
                    errors.append(f"VortexGramChatList.java: missing required Stage 5.2a method {req_m}()")
            if "getFoldersMeta" not in kt_txt:
                errors.append(f"{cl_patch.name}: missing getFoldersMeta injection")
            if re.search(r':[A-Za-z0-9_]+\s*\n\s*move-result', kt_txt):
                errors.append(f"{cl_patch.name}: ART VerifyError risk: branch label immediately before move-result*")
            if ".instructions.orEmpty()" in kt_txt:
                errors.append(f"{cl_patch.name}: Iterable<Instruction> has no .orEmpty() (use ?: emptyList())")
            for bad_h in ("findMethodNoArgs(", "getFieldValue(", "findField("):
                if bad_h in java_txt:
                    errors.append(f"VortexGramChatList.java: undefined helper {bad_h} (use findMethodInHierarchy/getFieldRaw/findFieldInHierarchy)")
            # 8. Verify Telegram drawable lookup includes org.telegram.messenger.web (renamed package breaks getPackageName-only lookup)
            if "resolveTgDrawable" in java_txt and "org.telegram.messenger.web" not in java_txt:
                errors.append("VortexGramChatList.java: resolveTgDrawable must include org.telegram.messenger.web package fallback")
            # 9. Stage 5.1 fix8 guardrails: News/Settings strictly from (I)BaseFragment factory, u0 FAB fingerprint, hybrid Chats long-tap
            if "mtCls.superclass" not in kt_txt or "createFragMethod" not in kt_txt:
                errors.append(f"{cl_patch.name}: mtNewsFragClass/mtSettingsFragClass must resolve inside (I)BaseFragment excluding mtCls.superclass")
            if "setScrimViewBackgroundColor" in kt_txt:
                errors.append(f"{cl_patch.name}: forbidden broken setScrimViewBackgroundColor heuristic for dlgFabField (matches E1 instead of u0)")
            if "tabs[0].setOnLongClickListener" in java_txt:
                errors.append("VortexGramChatList.java: do not override tabs[0] OnLongClickListener (breaks native folder list; use onChatsLongTapMenu hook)")
            if '"getClientUserId"' in java_txt:
                errors.append("VortexGramChatList.java: forbidden R8-obfuscated getClientUserId reflection (use TLRPC$User.id from UserConfig)")
            if '"scrollToMessagePosition"' in kt_txt:
                errors.append(f"{cl_patch.name}: scrollToMessagePosition is a method name, not a const-string (breaks chatActivityType)")
            # 10. Automated Zero Dead Code gate for VortexGramChatList (private methods/fields + cl_* locale keys)
            for cls_name, pkg_imp in [
                ("WeakHashMap", "import java.util.WeakHashMap;"),
                ("Drawable", "import android.graphics.drawable.Drawable;"),
                ("ColorFilter", "import android.graphics.ColorFilter;"),
                ("PixelFormat", "import android.graphics.PixelFormat;"),
            ]:
                if re.search(rf'\b{cls_name}\b', java_txt) and pkg_imp not in java_txt:
                    errors.append(f"VortexGramChatList.java: missing {pkg_imp}")
            for pm in re.findall(r'private static \S+ (\w+)\(', java_txt):
                if len(re.findall(rf'\b{pm}\b', java_txt)) <= 1:
                    errors.append(f"VortexGramChatList.java: dead private method {pm}()")
            loc_file = ext_dir / "VortexGramLocales.java"
            if loc_file.exists():
                loc_txt = loc_file.read_text(encoding="utf-8")
                other_code = kt_txt + "\n" + "\n".join(
                    jf.read_text(encoding="utf-8") for jf in ext_dir.glob("*.java") if jf.name != "VortexGramLocales.java"
                )
                for ck in sorted(set(re.findall(r'"(cl_[a-z0-9_]+)"', loc_txt))):
                    if ck not in other_code:
                        errors.append(f"VortexGramLocales.java: dead locale key {ck}")

    # 11. Automatic Safe Mode gateway gate: all feature preference reads in VortexGramPrefs.java
    #     must go through readBool / readInt / readFloat / readStr / readStringSet (never direct prefs(...).get*).
    prefs_file = ext_dir / "VortexGramPrefs.java"
    if prefs_file.exists():
        prefs_lines = prefs_file.read_text(encoding="utf-8").splitlines()
        raw_allowlist = {
            "checkSafeModeOnStartup", "ensureFeatureTimestamps", "ensureAutoDotsSynced",
            "isAutoDotActiveForKey", "isVerboseLogging", "getHighlightDays",
            "hasPendingCrashDialog", "isFeatureNew", "getAllPrefsMap", "applyBackupMap",
            "ensureDeletedCache", "getAutoDownloadTitle", "updateDialogIdList",
            "getAppIcon", "getNotifIcon", "getLogExportTreeUri", "getLastEmergencyDumpMs",
            "readBool", "readInt", "readFloat", "readStr", "readStringSet",
        }
        cur_m = "TOP"
        for lineno, line in enumerate(prefs_lines, 1):
            m_sig = re.match(r"\s+(?:public|private|protected)\s+static\s+[\w.<>, \[\]?]+\s+(\w+)\s*\(", line)
            if m_sig:
                cur_m = m_sig.group(1)
            if re.search(r"\bprefs\([^)]*\)\.get(Boolean|Int|Long|Float|String|StringSet|All)\s*\(", line):
                errors.append(f"VortexGramPrefs.java:{lineno} [{cur_m}]: direct prefs().get* bypasses Safe Mode (use readBool/readInt/readFloat/readStr/readStringSet)")
            if "rawPrefs(" in line and not line.strip().startswith("private static SharedPreferences rawPrefs(") and cur_m not in raw_allowlist:
                errors.append(f"VortexGramPrefs.java:{lineno} [{cur_m}]: rawPrefs() is restricted to system/metadata methods (use Safe Mode gateway)")

    # 12. Permanent Uniform Switch gate: all toggles in extensions/ must use VortexGramOneUi.createSwitchRow / OneUiSwitch
    for jf in sorted(ext_dir.glob("*.java")):
        jtxt = jf.read_text(encoding="utf-8")
        if re.search(r"\bnew\s+(?:android\.widget\.)?Switch(?:Compat)?\s*\(", jtxt) or "import android.widget.Switch;" in jtxt:
            errors.append(f"{jf.name}: forbidden native Switch/SwitchCompat; all toggles must use VortexGramOneUi.createSwitchRow / OneUiSwitch (40x22 dp)")

    if errors:
        for e in errors:
            print(f"[FAIL] {e}")
        return 1
    print(f"[OK] VortexGram verify_release passed (version={version}, dev={args.dev})")
    return 0


if __name__ == "__main__":
    sys.exit(main())
