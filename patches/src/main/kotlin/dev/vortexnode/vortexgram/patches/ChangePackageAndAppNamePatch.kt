package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import app.morphe.patcher.patch.resourcePatch
import app.morphe.patcher.patch.stringOption
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import org.w3c.dom.Element

private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
private const val DEFAULT_PATCHED_PACKAGE = "dev.vortexnode.gram"
private const val DEFAULT_PATCHED_APP_NAME = "VortexGram"
private const val ORIGINAL_APP_NAME = "Telegram"

private val PACKAGE_NAME_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

private val TELEGRAM_AUTHORITY_SUFFIXES = setOf(
    "provider",
    "notification_image_provider",
    "call_sound_provider",
    "mlkitinitprovider",
    "firebaseinitprovider",
    "androidx-startup",
)

private object VortexGramPackageRenameTarget {
    @Volatile
    var packageName: String = DEFAULT_PATCHED_PACKAGE

    @Volatile
    var appName: String = DEFAULT_PATCHED_APP_NAME
}

private val changePackageAndAppNameResourcePatch = resourcePatch(
    description = "Side-by-side install alongside official Telegram (enabled by default):\n• Changes package name & app display name (dev.vortexnode.gram / VortexGram)\n• Rewrites permissions, FileProvider authorities, deep links & internal content:// URIs\n• Preserves Firebase push notifications (FCM) & full isolation from stock Telegram",
) {
    compatibleWith(TELEGRAM_COMPAT)

    finalize {
        val newPackage = VortexGramPackageRenameTarget.packageName
        val newAppName = VortexGramPackageRenameTarget.appName

        document("AndroidManifest.xml").use { manifest ->
            val root = manifest.documentElement
                ?: error("AndroidManifest.xml is missing root <manifest> element")
            val application = root.getElementsByTagName("application").item(0) as? Element
                ?: error("AndroidManifest.xml is missing <application> element")

            if (newPackage != TARGET_PACKAGE) {
                root.setAttribute("package", newPackage)
                rewriteManifestForClone(root, application, TARGET_PACKAGE, newPackage)
            }

            if (newAppName != ORIGINAL_APP_NAME) {
                setAndroidLabel(application, newAppName)
                rewriteAppLabels(root, newAppName)
            }
        }

        val resDir = get("res")
        if (newPackage != TARGET_PACKAGE && resDir.exists() && resDir.isDirectory) {
            val pkgUtf8 = TARGET_PACKAGE.toByteArray(Charsets.UTF_8)
            val pkgUtf16 = TARGET_PACKAGE.toByteArray(Charsets.UTF_16LE)
            val candidateRelPaths = linkedSetOf(
                "res/xml/shortcuts.xml",
                "res/xml/auth.xml",
                "res/xml/sync_contacts.xml",
                "res/xml/contacts.xml",
                "res/xml/provider_paths.xml",
            )
            resDir.listFiles()?.forEach { entry ->
                if (entry.isDirectory && (entry.name == "xml" || entry.name.startsWith("xml-"))) {
                    entry.listFiles()?.forEach { xmlFile ->
                        if (xmlFile.isFile && xmlFile.name.endsWith(".xml")) {
                            candidateRelPaths.add("res/${entry.name}/${xmlFile.name}")
                        }
                    }
                }
            }
            for (relPath in candidateRelPaths) {
                val xmlFile = get(relPath)
                if (!xmlFile.exists() || !xmlFile.isFile) continue
                val bytes = xmlFile.readBytes()
                val isBinaryAxml = bytes.size >= 36 &&
                    bytes[0] == 0x03.toByte() && bytes[1] == 0x00.toByte() &&
                    bytes[2] == 0x08.toByte() && bytes[3] == 0x00.toByte()
                val shouldInspect = containsBytes(bytes, pkgUtf8) || containsBytes(bytes, pkgUtf16)
                if (!shouldInspect) continue
                if (isBinaryAxml) {
                    try {
                        patchBinaryXmlPackageStrings(xmlFile, bytes, TARGET_PACKAGE, newPackage)
                    } catch (_: Throwable) {}
                    continue
                }
                try {
                    document(relPath).use { doc ->
                        val nodes = doc.getElementsByTagName("*")
                        for (i in 0 until nodes.length) {
                            val el = nodes.item(i) as? Element ?: continue
                            val tp = getAndroidAttr(el, "targetPackage")
                            if (tp == TARGET_PACKAGE) {
                                setAndroidAttr(el, "targetPackage", newPackage)
                            }
                            val at = getAndroidAttr(el, "accountType")
                            if (at == TARGET_PACKAGE) {
                                setAndroidAttr(el, "accountType", newPackage)
                            }
                        }
                    }
                } catch (_: Throwable) {}
            }
        }

        if (newAppName != ORIGINAL_APP_NAME) {
            if (resDir.exists() && resDir.isDirectory) {
                resDir.listFiles()?.forEach { valuesDir ->
                    if (valuesDir.isDirectory && (valuesDir.name == "values" || valuesDir.name.startsWith("values-"))) {
                        val stringsFile = java.io.File(valuesDir, "strings.xml")
                        if (stringsFile.exists() && stringsFile.isFile) {
                            val content = stringsFile.readText(Charsets.UTF_8)
                            if (content.contains("name=\"AppName\"")) {
                                val escaped = escapeXmlText(newAppName)
                                val updated = content.replace(
                                    Regex("""(<string\s+name="AppName"[^>]*>)[^<]*(</string>)""")
                                ) { m -> m.groupValues[1] + escaped + m.groupValues[2] }
                                if (updated != content) {
                                    stringsFile.writeText(updated, Charsets.UTF_8)
                                }
                            }
                        }
                    }
                }
            }

            // Also patch string/AppName (0x7f0f0000 -> typeId=0x0f, entryId=0x0000) in resources.arsc
            val arscFile = get("resources.arsc")
            if (arscFile.exists() && arscFile.isFile) {
                patchResourcesArscAppName(arscFile, newAppName)
            }
        }
    }
}

@Suppress("unused")
val changePackageAndAppNamePatch = bytecodePatch(
    name = "Change package and app name",
    description = "Side-by-side install alongside official Telegram (enabled by default):\n• Changes package name & app display name (dev.vortexnode.gram / VortexGram)\n• Rewrites permissions, FileProvider authorities, deep links & internal content:// URIs\n• Preserves Firebase push notifications (FCM) & full isolation from stock Telegram",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(changePackageAndAppNameResourcePatch)

    val targetPackageName = stringOption(
        key = "package_name",
        default = DEFAULT_PATCHED_PACKAGE,
        values = linkedMapOf(
            DEFAULT_PATCHED_PACKAGE to DEFAULT_PATCHED_PACKAGE,
            TARGET_PACKAGE to TARGET_PACKAGE,
        ),
        title = "Package name",
        description = "Android package name for the patched app (dev.vortexnode.gram for side-by-side install, or original org.telegram.messenger.web).",
        required = true,
    ) { value ->
        value != null && PACKAGE_NAME_REGEX.matches(value.trim())
    }

    val targetAppName = stringOption(
        key = "app_name",
        default = DEFAULT_PATCHED_APP_NAME,
        values = linkedMapOf(
            DEFAULT_PATCHED_APP_NAME to DEFAULT_PATCHED_APP_NAME,
            ORIGINAL_APP_NAME to ORIGINAL_APP_NAME,
        ),
        title = "App name",
        description = "Launcher display name for the patched app (VortexGram or original Telegram).",
        required = true,
    ) { value ->
        !value.isNullOrBlank()
    }

    execute {
        val newPackage = checkNotNull(targetPackageName.value).trim()
        val newAppName = checkNotNull(targetAppName.value).trim()
        require(PACKAGE_NAME_REGEX.matches(newPackage)) {
            "Invalid package name: '$newPackage'"
        }
        require(newAppName.isNotEmpty()) {
            "App name cannot be blank"
        }

        VortexGramPackageRenameTarget.packageName = newPackage
        VortexGramPackageRenameTarget.appName = newAppName

        if (newPackage == TARGET_PACKAGE) return@execute

        val classesToPatch = mutableListOf<String>()
        classDefForEach { classDef ->
            if (classDef.type.startsWith("Ldev/vortexnode/vortexgram/")) return@classDefForEach
            val hasCandidate = classDef.methods.any { method ->
                method.implementation?.instructions?.any { insn ->
                    if (insn.opcode == Opcode.CONST_STRING || insn.opcode == Opcode.CONST_STRING_JUMBO) {
                        val str = ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string
                        str != null && rewriteCloneString(str, newPackage) != str
                    } else {
                        false
                    }
                } == true
            }
            if (hasCandidate) {
                classesToPatch.add(classDef.type)
            }
        }

        for (classType in classesToPatch) {
            val mutableClass = mutableClassDefBy(classType)
            for (method in mutableClass.methods) {
                val impl = method.implementation ?: continue
                val instructions = impl.instructions
                for (index in instructions.indices) {
                    val insn = instructions[index]
                    if (insn.opcode != Opcode.CONST_STRING && insn.opcode != Opcode.CONST_STRING_JUMBO) continue
                    val ref = (insn as? ReferenceInstruction)?.reference as? StringReference ?: continue
                    val original = ref.string
                    val updated = rewriteCloneString(original, newPackage)
                    if (updated != original) {
                        val reg = (insn as OneRegisterInstruction).registerA
                        method.replaceInstruction(index, "const-string v$reg, \"${escapeSmali(updated)}\"")
                    }
                }
            }
        }
    }
}

private fun rewriteCloneString(value: String, newPkg: String): String {
    val oldPkg = TARGET_PACKAGE
    return when {
        value == oldPkg -> newPkg

        value.startsWith("content://$oldPkg/") ||
            value.startsWith("content://$oldPkg.") ||
            value == "content://$oldPkg" ->
            "content://$newPkg" + value.removePrefix("content://$oldPkg")

        value.startsWith("/data/data/$oldPkg") ->
            "/data/data/$newPkg" + value.removePrefix("/data/data/$oldPkg")

        value.startsWith("$oldPkg.permission.") ||
            value == "$oldPkg.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION" ->
            newPkg + value.removePrefix(oldPkg)

        value.startsWith("$oldPkg.") && TELEGRAM_AUTHORITY_SUFFIXES.contains(value.removePrefix("$oldPkg.")) ->
            newPkg + value.removePrefix(oldPkg)

        else -> value
    }
}

private fun escapeSmali(input: String): String =
    input.replace("\\", "\\\\").replace("\"", "\\\"")

private fun escapeXmlText(input: String): String =
    input.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "\\'")

private fun setAndroidLabel(el: Element, value: String) {
    try { el.removeAttributeNS(ANDROID_NS, "label") } catch (_: Throwable) {}
    try { el.removeAttribute("android:label") } catch (_: Throwable) {}
    el.setAttributeNS(ANDROID_NS, "android:label", value)
}

private fun setAndroidAttr(el: Element, localName: String, value: String) {
    try { el.removeAttributeNS(ANDROID_NS, localName) } catch (_: Throwable) {}
    try { el.removeAttribute("android:$localName") } catch (_: Throwable) {}
    el.setAttributeNS(ANDROID_NS, "android:$localName", value)
}

private fun getAndroidAttr(el: Element, localName: String): String {
    val nsVal = el.getAttributeNS(ANDROID_NS, localName)
    if (!nsVal.isNullOrEmpty()) return nsVal
    return el.getAttribute("android:$localName")
}

private fun containsBytes(haystack: ByteArray, needle: ByteArray): Boolean {
    if (needle.isEmpty() || haystack.size < needle.size) return false
    outer@ for (i in 0..haystack.size - needle.size) {
        for (j in needle.indices) {
            if (haystack[i + j] != needle[j]) continue@outer
        }
        return true
    }
    return false
}

private fun rewriteAppLabels(root: Element, newAppName: String) {
    val allElements = root.getElementsByTagName("*")
    for (i in 0 until allElements.length) {
        val el = allElements.item(i) as? Element ?: continue
        val label = getAndroidAttr(el, "label")
        if (label == "@string/AppName" || label == "@0x7f0f0000") {
            setAndroidLabel(el, newAppName)
        }
    }
}

private fun rewriteManifestForClone(
    root: Element,
    application: Element,
    oldPkg: String,
    newPkg: String,
) {
    val declaredPermRemap = mutableMapOf<String, String>()
    val permissionNodes = root.getElementsByTagName("permission")
    for (i in 0 until permissionNodes.length) {
        val el = permissionNodes.item(i) as? Element ?: continue
        val permName = getAndroidAttr(el, "name")
        if (permName.isEmpty()) continue
        val renamed = if (permName.startsWith("$oldPkg.")) {
            newPkg + permName.removePrefix(oldPkg)
        } else {
            "$newPkg.$permName"
        }
        declaredPermRemap[permName] = renamed
        setAndroidAttr(el, "name", renamed)
    }

    val allElements = root.getElementsByTagName("*")
    for (i in 0 until allElements.length) {
        val el = allElements.item(i) as? Element ?: continue
        when (el.tagName) {
            "uses-permission" -> remapAttrIfPresent(el, "name", declaredPermRemap)
            "activity", "activity-alias", "service", "receiver" ->
                remapAttrIfPresent(el, "permission", declaredPermRemap)
            "provider" -> {
                remapAttrIfPresent(el, "permission", declaredPermRemap)
                remapAttrIfPresent(el, "readPermission", declaredPermRemap)
                remapAttrIfPresent(el, "writePermission", declaredPermRemap)
            }
        }
    }

    val appProviders = application.getElementsByTagName("provider")
    for (i in 0 until appProviders.length) {
        val el = appProviders.item(i) as? Element ?: continue
        val authorities = getAndroidAttr(el, "authorities")
        if (authorities.isEmpty()) continue
        val updated = authorities
            .split(";")
            .joinToString(";") { part ->
                val trimmed = part.trim()
                when {
                    trimmed.isEmpty() -> trimmed
                    trimmed == oldPkg || trimmed.startsWith("$oldPkg.") ->
                        newPkg + trimmed.removePrefix(oldPkg)
                    trimmed.startsWith("$newPkg.") -> trimmed
                    else -> "$newPkg.$trimmed"
                }
            }
        setAndroidAttr(el, "authorities", updated)
    }

    val manifestAll = root.getElementsByTagName("*")
    for (i in 0 until manifestAll.length) {
        val el = manifestAll.item(i) as? Element ?: continue
        when (el.tagName) {
            "meta-data" -> {
                val v = getAndroidAttr(el, "value")
                if (v.isNotEmpty()) {
                    val updated = rewriteCloneString(v, newPkg)
                    if (updated != v) setAndroidAttr(el, "value", updated)
                }
            }
            "package" -> {
                if (getAndroidAttr(el, "name") == oldPkg) {
                    setAndroidAttr(el, "name", newPkg)
                }
            }
            "activity", "activity-alias" -> {
                val aff = getAndroidAttr(el, "taskAffinity")
                if (aff == oldPkg || aff.startsWith("$oldPkg.")) {
                    setAndroidAttr(el, "taskAffinity", newPkg + aff.removePrefix(oldPkg))
                }
            }
        }
    }
}

private fun remapAttrIfPresent(el: Element, attrLocalName: String, remap: Map<String, String>) {
    val current = getAndroidAttr(el, attrLocalName)
    val updated = remap[current]
    if (updated != null) {
        setAndroidAttr(el, attrLocalName, updated)
    }
}

private fun patchResourcesArscAppName(arscFile: java.io.File, newAppName: String) {
    val data = arscFile.readBytes()
    if (data.size < 40) return
    val buf = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    val tableType = buf.getShort(0).toInt() and 0xFFFF
    val tableHdrSize = buf.getShort(2).toInt() and 0xFFFF
    if (tableType != 0x0002 || tableHdrSize < 12) return

    val spOff = tableHdrSize
    val spType = buf.getShort(spOff).toInt() and 0xFFFF
    val spHdrSize = buf.getShort(spOff + 2).toInt() and 0xFFFF
    val spChunkSize = buf.getInt(spOff + 4)
    if (spType != 0x0001 || spHdrSize < 28) return

    val strCount = buf.getInt(spOff + 8)
    val styleCount = buf.getInt(spOff + 12)
    val flags = buf.getInt(spOff + 16)
    val stringsStart = buf.getInt(spOff + 20)
    val stylesStart = buf.getInt(spOff + 24)
    val isUtf8 = (flags and 0x100) != 0

    val newStrBytes = if (isUtf8) {
        val u8 = newAppName.toByteArray(Charsets.UTF_8)
        val u16Len = newAppName.length
        val out = java.io.ByteArrayOutputStream()
        if (u16Len >= 0x80) {
            out.write(0x80 or ((u16Len shr 8) and 0x7F))
            out.write(u16Len and 0xFF)
        } else {
            out.write(u16Len)
        }
        if (u8.size >= 0x80) {
            out.write(0x80 or ((u8.size shr 8) and 0x7F))
            out.write(u8.size and 0xFF)
        } else {
            out.write(u8.size)
        }
        out.write(u8)
        out.write(0)
        out.toByteArray()
    } else {
        val u16 = newAppName.toByteArray(Charsets.UTF_16LE)
        val out = java.io.ByteArrayOutputStream()
        val len = newAppName.length
        out.write(len and 0xFF)
        out.write((len shr 8) and 0xFF)
        out.write(u16)
        out.write(0)
        out.write(0)
        out.toByteArray()
    }

    val oldStrEnd = if (stylesStart != 0) (spOff + stylesStart) else (spOff + spChunkSize)
    val oldStrDataLen = oldStrEnd - (spOff + stringsStart)
    val pad = (4 - ((oldStrDataLen + newStrBytes.size) % 4)) % 4
    val newStrBytesPadded = newStrBytes + ByteArray(pad)
    val newStrIdx = strCount

    val strOffsEnd = spOff + 28 + strCount * 4
    val styleOffsEnd = spOff + stringsStart

    val newStringsStart = stringsStart + 4
    val newStylesStart = if (stylesStart != 0) (stylesStart + 4 + newStrBytesPadded.size) else 0
    val newSpChunkSize = spChunkSize + 4 + newStrBytesPadded.size

    val out = java.io.ByteArrayOutputStream(data.size + 4 + newStrBytesPadded.size)
    out.write(data, 0, tableHdrSize)

    val spHdr = java.nio.ByteBuffer.allocate(28).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    spHdr.putShort(spType.toShort())
    spHdr.putShort(spHdrSize.toShort())
    spHdr.putInt(newSpChunkSize)
    spHdr.putInt(strCount + 1)
    spHdr.putInt(styleCount)
    spHdr.putInt(flags)
    spHdr.putInt(newStringsStart)
    spHdr.putInt(newStylesStart)
    out.write(spHdr.array())

    out.write(data, spOff + 28, strOffsEnd - (spOff + 28))
    val newOffBuf = java.nio.ByteBuffer.allocate(4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    newOffBuf.putInt(oldStrDataLen)
    out.write(newOffBuf.array())
    if (styleOffsEnd > strOffsEnd) {
        out.write(data, strOffsEnd, styleOffsEnd - strOffsEnd)
    }
    out.write(data, spOff + stringsStart, oldStrDataLen)
    out.write(newStrBytesPadded)
    if (stylesStart != 0) {
        out.write(data, spOff + stylesStart, (spOff + spChunkSize) - (spOff + stylesStart))
    }

    val pkgOff = out.size()
    out.write(data, spOff + spChunkSize, data.size - (spOff + spChunkSize))

    val patched = out.toByteArray()
    val pBuf = java.nio.ByteBuffer.wrap(patched).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    pBuf.putInt(4, patched.size)

    // Patch string/AppName (0x7f0f0000 -> typeId=0x0f, entryId=0x0000) across all locales
    if (pkgOff + 8 <= patched.size) {
        val pType = pBuf.getShort(pkgOff).toInt() and 0xFFFF
        val pHdrSize = pBuf.getShort(pkgOff + 2).toInt() and 0xFFFF
        val pChunkSize = pBuf.getInt(pkgOff + 4)
        if (pType == 0x0200) {
            var pos = pkgOff + pHdrSize
            val pkgEnd = pkgOff + pChunkSize
            while (pos + 8 <= pkgEnd && pos + 8 <= patched.size) {
                val cType = pBuf.getShort(pos).toInt() and 0xFFFF
                val cHdr = pBuf.getShort(pos + 2).toInt() and 0xFFFF
                val cSize = pBuf.getInt(pos + 4)
                if (cSize <= 0) break
                if (cType == 0x0201 && pos + 20 <= patched.size) {
                    val typeId = patched[pos + 8].toInt() and 0xFF
                    val entryCount = pBuf.getInt(pos + 12)
                    val entriesStart = pBuf.getInt(pos + 16)
                    if (typeId == 0x0f && entryCount > 0) {
                        val offsetsBase = pos + cHdr
                        if (offsetsBase + 4 <= patched.size) {
                            val eoff = pBuf.getInt(offsetsBase)
                            if (eoff != -1) {
                                val ep = pos + entriesStart + eoff
                                if (ep + 16 <= patched.size) {
                                    val eflags = pBuf.getShort(ep + 2).toInt() and 0xFFFF
                                    if ((eflags and 1) == 0) {
                                        val valType = patched[ep + 8 + 3].toInt() and 0xFF
                                        if (valType == 3) {
                                            pBuf.putInt(ep + 8 + 4, newStrIdx)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                pos += cSize
            }
        }
    }

    arscFile.writeBytes(patched)
}

private fun patchBinaryXmlPackageStrings(
    xmlFile: java.io.File,
    data: ByteArray,
    oldPkg: String,
    newPkg: String,
) {
    if (data.size < 36) return
    val buf = java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    val fType = buf.getShort(0).toInt() and 0xFFFF
    val fHdr = buf.getShort(2).toInt() and 0xFFFF
    if (fType != 0x0003 || fHdr < 8 || fHdr + 28 > data.size) return

    val spOff = fHdr
    val spType = buf.getShort(spOff).toInt() and 0xFFFF
    val spHdr = buf.getShort(spOff + 2).toInt() and 0xFFFF
    val spSize = buf.getInt(spOff + 4)
    if (spType != 0x0001 || spHdr < 28 || spOff + spSize > data.size) return

    val strCount = buf.getInt(spOff + 8)
    val styleCount = buf.getInt(spOff + 12)
    val flags = buf.getInt(spOff + 16)
    val strStart = buf.getInt(spOff + 20)
    val styleStart = buf.getInt(spOff + 24)
    val isUtf8 = (flags and 0x100) != 0
    if (strCount <= 0 || spOff + 28 + strCount * 4 > data.size) return

    val base = spOff + strStart
    val strings = ArrayList<String>(strCount)
    for (i in 0 until strCount) {
        val off = buf.getInt(spOff + 28 + i * 4)
        var p = base + off
        if (p < base || p >= data.size) return
        val s = if (isUtf8) {
            val b1 = data[p++].toInt() and 0xFF
            if ((b1 and 0x80) != 0) p++
            var u8Len = data[p++].toInt() and 0xFF
            if ((u8Len and 0x80) != 0) {
                u8Len = ((u8Len and 0x7F) shl 8) or (data[p++].toInt() and 0xFF)
            }
            if (p + u8Len > data.size) return
            String(data, p, u8Len, Charsets.UTF_8)
        } else {
            var u16Len = buf.getShort(p).toInt() and 0xFFFF
            p += 2
            if ((u16Len and 0x8000) != 0) {
                u16Len = ((u16Len and 0x7FFF) shl 16) or (buf.getShort(p).toInt() and 0xFFFF)
                p += 2
            }
            if (p + u16Len * 2 > data.size) return
            String(data, p, u16Len * 2, Charsets.UTF_16LE)
        }
        strings.add(s)
    }

    var changed = false
    val newStrings = ArrayList<String>(strCount)
    for (s in strings) {
        val updated = rewriteCloneString(s, newPkg)
        if (updated != s) changed = true
        newStrings.add(updated)
    }
    if (!changed) return

    val strBuf = java.io.ByteArrayOutputStream()
    val newOffsets = IntArray(strCount)
    for (i in 0 until strCount) {
        newOffsets[i] = strBuf.size()
        val s = newStrings[i]
        if (isUtf8) {
            val u8 = s.toByteArray(Charsets.UTF_8)
            val u16Len = s.length
            if (u16Len >= 0x80) {
                strBuf.write(0x80 or ((u16Len shr 8) and 0x7F))
                strBuf.write(u16Len and 0xFF)
            } else {
                strBuf.write(u16Len)
            }
            if (u8.size >= 0x80) {
                strBuf.write(0x80 or ((u8.size shr 8) and 0x7F))
                strBuf.write(u8.size and 0xFF)
            } else {
                strBuf.write(u8.size)
            }
            strBuf.write(u8)
            strBuf.write(0)
        } else {
            val u16 = s.toByteArray(Charsets.UTF_16LE)
            val u16Len = s.length
            if (u16Len >= 0x8000) {
                val hi = 0x8000 or ((u16Len shr 16) and 0x7FFF)
                val lo = u16Len and 0xFFFF
                strBuf.write(hi and 0xFF); strBuf.write((hi shr 8) and 0xFF)
                strBuf.write(lo and 0xFF); strBuf.write((lo shr 8) and 0xFF)
            } else {
                strBuf.write(u16Len and 0xFF); strBuf.write((u16Len shr 8) and 0xFF)
            }
            strBuf.write(u16)
            strBuf.write(0); strBuf.write(0)
        }
    }
    while (strBuf.size() % 4 != 0) {
        strBuf.write(0)
    }
    val newStrBytes = strBuf.toByteArray()
    val oldStrEnd = if (styleStart != 0) (spOff + styleStart) else (spOff + spSize)
    val oldStrLen = oldStrEnd - base
    val delta = newStrBytes.size - oldStrLen
    val newSpSize = spSize + delta
    val newStyleStart = if (styleStart != 0) (styleStart + delta) else 0

    val out = java.io.ByteArrayOutputStream(data.size + delta)
    val fHdrBuf = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    fHdrBuf.putShort(fType.toShort())
    fHdrBuf.putShort(fHdr.toShort())
    fHdrBuf.putInt(data.size + delta)
    out.write(fHdrBuf.array())
    if (spOff > 8) out.write(data, 8, spOff - 8)

    val spHdrBuf = java.nio.ByteBuffer.allocate(28).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    spHdrBuf.putShort(spType.toShort())
    spHdrBuf.putShort(spHdr.toShort())
    spHdrBuf.putInt(newSpSize)
    spHdrBuf.putInt(strCount)
    spHdrBuf.putInt(styleCount)
    spHdrBuf.putInt(flags)
    spHdrBuf.putInt(strStart)
    spHdrBuf.putInt(newStyleStart)
    out.write(spHdrBuf.array())

    val offBuf = java.nio.ByteBuffer.allocate(strCount * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
    for (off in newOffsets) offBuf.putInt(off)
    out.write(offBuf.array())

    val styleOffStart = spOff + 28 + strCount * 4
    if (base > styleOffStart) {
        out.write(data, styleOffStart, base - styleOffStart)
    }
    out.write(newStrBytes)
    if (oldStrEnd < data.size) {
        out.write(data, oldStrEnd, data.size - oldStrEnd)
    }
    xmlFile.writeBytes(out.toByteArray())
}
