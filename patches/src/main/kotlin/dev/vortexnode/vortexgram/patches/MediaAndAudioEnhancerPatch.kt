package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val MEDIA_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"
private const val MEDIA_INPUT_TOOLS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramInputTools;"
private const val MEDIA_TOOLS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramMediaTools;"
private const val AUDIO_PLAYER_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramAudioPlayer;"

@Suppress("unused")
val mediaAndAudioEnhancerPatch = bytecodePatch(
    name = "Media & Audio Enhancer",
    description = "Video player, voice & media controls (toggles start OFF):\n• Start fullscreen videos muted (Volume + unmutes, Volume - stays muted)\n• Auto-pause media (independent minimize & screen-lock toggles for Video, Video notes & Voice; skips PiP & music)\n• Stop video prefetch on pause (cuts background video streaming traffic while paused), compact video speed & buffer HUD, configurable double-tap seek step (5/10/15/30 s)\n• Enhanced media send menu (unified long-press Send in gallery & editor: video note, uncompressed, spoiler; hides top duplicates)\n• Clear specific chat cache with size preview (in chat 3-dots menu & chat-list multi-select)\n• Default video quality (Best / Auto / 1080p-360p), HD photo default, smart faster downloads (>= 3 MB) & download diagnostics\n• Rear camera for video notes, keep original filenames, hide camera tile, voice in full player, no auto-next voice & per-chat auto-download whitelist\n• Play GIFs in the full video player (seekbar, pause & speed) & auto-preserve album captions when reordering photos",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        val HOOKS_CLASS = MEDIA_HOOKS_CLASS
        val INPUT_TOOLS_CLASS = MEDIA_INPUT_TOOLS_CLASS
        val appLoaderDef = findApplicationLoaderDef()

        // 0. Mark Media & Audio Enhancer patch as present in ApplicationLoader.onCreate()V

        // 23. Native 60 FPS for Round Video (Camera2 session cap bypass + minFrameDuration tolerance + telemetry)
        //     + structural resolver for Telegram native round-video/RNNoise (Lg3g) & SharedConfig (inappCamera/forceForumTabs)
        var rvCapPatched = false
        var rvNsPatched = false
        var rvLogPatched = false

        var ll9ClsType: String? = null
        var ol9ClsType: String? = null
        var g3gClsType: String? = null
        var g3gNoiseField = ""
        var g3gOutResField = ""
        var g3gCamResField = ""
        var g3gFpsField = ""
        var g3gBitrateField = ""
        var y04Type: String? = null
        var y04SetMethod = ""
        var oq5Type: String? = null
        var oq5FlagField = ""
        var oq5ValField = ""
        var sharedConfigType = ""
        var inappCameraField = ""
        var forceForumTabsField = ""

        classDefForEach { cls ->
            if (ll9ClsType == null) {
                var hasCap = false
                var hasSel = false
                for (m in cls.methods) {
                    val insns = m.implementation?.instructions ?: continue
                    for (insn in insns) {
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (ref is StringReference) {
                            if (ref.string == "60 fps session capability: front=") hasCap = true
                            if (ref.string == "fps selection: id=") hasSel = true
                        }
                    }
                }
                if (hasCap && hasSel) ll9ClsType = cls.type
            }
            if (ol9ClsType == null) {
                val hasRvPrefix = cls.methods.any { m ->
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "RoundVideo["
                    } == true
                }
                if (hasRvPrefix) ol9ClsType = cls.type
            }
            if (g3gClsType == null) {
                val clinit = cls.methods.firstOrNull { it.name == "<clinit>" }
                val insns = clinit?.implementation?.instructions?.toList()
                if (insns != null) {
                    var hasNoise = false
                    var hasFps = false
                    for (insn in insns) {
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (ref is StringReference) {
                            if (ref.string == "audio_recorder_noise_suppression") hasNoise = true
                            if (ref.string == "round_video_frame_rate") hasFps = true
                        }
                    }
                    if (hasNoise && hasFps) {
                        g3gClsType = cls.type
                        for (i in insns.indices) {
                            val ref = (insns[i] as? ReferenceInstruction)?.reference
                            if (ref is StringReference) {
                                val str = ref.string
                                if (str == "audio_recorder_noise_suppression" ||
                                    str == "round_video_output_resolution" ||
                                    str == "round_video_camera_resolution" ||
                                    str == "round_video_frame_rate"
                                ) {
                                    for (j in (i + 1) until minOf(insns.size, i + 8)) {
                                        val fref = (insns[j] as? ReferenceInstruction)?.reference
                                        if (insns[j].opcode == Opcode.SPUT_OBJECT && fref is FieldReference && fref.definingClass == cls.type) {
                                            when (str) {
                                                "audio_recorder_noise_suppression" -> g3gNoiseField = fref.name
                                                "round_video_output_resolution" -> g3gOutResField = fref.name
                                                "round_video_camera_resolution" -> g3gCamResField = fref.name
                                                "round_video_frame_rate" -> {
                                                    g3gFpsField = fref.name
                                                    y04Type = fref.type
                                                }
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (oq5Type == null) {
                for (m in cls.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    val hasBitrate = insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "round_video_video_bitrate"
                    }
                    if (hasBitrate) {
                        oq5Type = cls.type
                        for (insn in insns) {
                            val fref = (insn as? ReferenceInstruction)?.reference
                            if (fref is FieldReference && fref.definingClass == cls.type) {
                                if (insn.opcode == Opcode.IPUT && fref.type == "I" && oq5ValField.isEmpty()) {
                                    oq5ValField = fref.name
                                } else if (insn.opcode == Opcode.IPUT_BOOLEAN && fref.type == "Z" && oq5FlagField.isEmpty()) {
                                    oq5FlagField = fref.name
                                }
                            }
                        }
                        break
                    }
                }
            }
            if (sharedConfigType.isEmpty() || inappCameraField.isEmpty() || forceForumTabsField.isEmpty()) {
                for (m in cls.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    var hasForce = false
                    var hasInapp = false
                    for (insn in insns) {
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (ref is StringReference) {
                            if (ref.string == "forceForumTabs") hasForce = true
                            if (ref.string == "inappCamera") hasInapp = true
                        }
                    }
                    if (!hasForce && !hasInapp) continue
                    for (i in insns.indices) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference
                        if (ref is StringReference && (ref.string == "forceForumTabs" || ref.string == "inappCamera")) {
                            for (j in (i + 1) until minOf(insns.size, i + 6)) {
                                val fref = (insns[j] as? ReferenceInstruction)?.reference
                                if (insns[j].opcode == Opcode.SGET_BOOLEAN && fref is FieldReference && fref.type == "Z") {
                                    if (sharedConfigType.isEmpty()) sharedConfigType = fref.definingClass
                                    if (fref.definingClass == sharedConfigType) {
                                        if (ref.string == "forceForumTabs" && forceForumTabsField.isEmpty()) {
                                            forceForumTabsField = fref.name
                                        }
                                        if (ref.string == "inappCamera" && inappCameraField.isEmpty()) {
                                            inappCameraField = fref.name
                                        }
                                    }
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }

        if (g3gClsType != null && oq5Type != null) {
            val g3gDef = classDefByOrNull(g3gClsType!!)
            g3gBitrateField = g3gDef?.fields?.firstOrNull { it.type == oq5Type }?.name ?: ""
        }
        if (y04Type != null) {
            val y04Def = classDefByOrNull(y04Type!!)
            y04SetMethod = y04Def?.methods?.firstOrNull {
                it.parameters == listOf("Ljava/lang/Enum;") && it.returnType == "V"
            }?.name ?: ""
        }

        if (ll9ClsType != null) {
            val mutLl9 = mutableClassDefBy(ll9ClsType!!)
            for (m in mutLl9.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                // A. Cap check bypass ("60 fps session capability: front=")
                if (!rvCapPatched) {
                    val capStrIdx = insns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "60 fps session capability: front="
                    }
                    if (capStrIdx > 0) {
                        var putIdx = -1
                        for (j in (capStrIdx - 1) downTo maxOf(0, capStrIdx - 15)) {
                            val fref = (insns[j] as? ReferenceInstruction)?.reference
                            if (insns[j].opcode == Opcode.IPUT_BOOLEAN && fref is FieldReference && fref.definingClass == ll9ClsType && fref.type == "Z") {
                                putIdx = j
                                break
                            }
                        }
                        if (putIdx >= 0) {
                            val valReg = (insns[putIdx] as TwoRegisterInstruction).registerA
                            if (valReg in 0..15) {
                                m.addInstructions(
                                    putIdx,
                                    """
                                    invoke-static {v$valReg}, $MEDIA_TOOLS_CLASS->filterRoundVideo60FpsDisable(Z)Z
                                    move-result v$valReg
                                    """.trimIndent(),
                                )
                                rvCapPatched = true
                            }
                        }
                    }
                }
                // B. minFrameDuration tolerance ("fps selection: id=")
                if (!rvNsPatched) {
                    val insnsNow = m.implementation?.instructions?.toList() ?: continue
                    val hasSel = insnsNow.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "fps selection: id="
                    }
                    if (hasSel) {
                        for (i in insnsNow.indices) {
                            val insn = insnsNow[i]
                            val lit = when (insn) {
                                is WideLiteralInstruction -> insn.wideLiteral
                                is NarrowLiteralInstruction -> insn.narrowLiteral.toLong()
                                else -> -1L
                            }
                            if (lit == 1_000_000_000L && insn is OneRegisterInstruction) {
                                val hasDivNear = ((i + 1) until minOf(insnsNow.size, i + 6)).any { k ->
                                    insnsNow[k].opcode == Opcode.DIV_LONG || insnsNow[k].opcode == Opcode.DIV_LONG_2ADDR
                                }
                                if (hasDivNear) {
                                    val reg = insn.registerA
                                    m.addInstructions(i + 1, "move-result-wide v$reg")
                                    m.replaceInstruction(i, "invoke-static {}, $MEDIA_TOOLS_CLASS->getRoundVideoNsPerSec()J")
                                    rvNsPatched = true
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }

        if (ol9ClsType != null) {
            val mutOl9 = mutableClassDefBy(ol9ClsType!!)
            val logMethod = mutOl9.methods.firstOrNull {
                it.name != "<init>" && it.parameters == listOf("Ljava/lang/String;") && it.returnType == "V"
            }
            if (logMethod != null) {
                logMethod.addInstructions(
                    0,
                    "invoke-static {p1}, $MEDIA_TOOLS_CLASS->onRoundVideoLog(Ljava/lang/String;)V",
                )
                rvLogPatched = true
            }
        }

        val g3gJavaName = (g3gClsType ?: "").removePrefix("L").removeSuffix(";").replace('/', '.')
        val scJavaName = sharedConfigType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val rvHookStatus = "rv60=${if (rvCapPatched && rvNsPatched && rvLogPatched) "ok" else "part"}(${if (rvCapPatched) "cap" else "-"}/${if (rvNsPatched) "ns" else "-"}/${if (rvLogPatched) "log" else "-"})"
        val rvNativeStatus = "rvcfg=${if (g3gJavaName.isNotEmpty() && scJavaName.isNotEmpty()) "ok" else "part"}"
        val packedRoundVideoBridge = listOf(
            "$rvHookStatus,$rvNativeStatus",
            g3gJavaName,
            g3gNoiseField,
            g3gOutResField,
            g3gCamResField,
            g3gFpsField,
            g3gBitrateField,
            y04SetMethod,
            oq5FlagField,
            oq5ValField,
            scJavaName,
            inappCameraField,
            forceForumTabsField,
        ).joinToString("|")

        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $MEDIA_TOOLS_CLASS->markMediaEnhancerPatched()V",
        )

        // 18. Media: Rear camera for video notes (Camera2 round-video recorder initial facing FRONT -> BACK)
        var facingEnumType: String? = null
        var backEnumFieldName: String? = null
        classDefForEach { cls ->
            if (facingEnumType != null || cls.superclass != "Ljava/lang/Enum;") return@classDefForEach
            val clinit = cls.methods.firstOrNull { it.name == "<clinit>" } ?: return@classDefForEach
            val insns = clinit.implementation?.instructions?.toList() ?: return@classDefForEach
            var hasFront = false
            var backStrIdx = -1
            for (i in insns.indices) {
                val ref = (insns[i] as? ReferenceInstruction)?.reference
                if (ref is StringReference) {
                    if (ref.string == "FRONT") hasFront = true
                    if (ref.string == "BACK") backStrIdx = i
                }
            }
            if (hasFront && backStrIdx >= 0) {
                for (i in (backStrIdx + 1) until minOf(insns.size, backStrIdx + 8)) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference
                    if (insns[i].opcode == Opcode.SPUT_OBJECT && ref is FieldReference && ref.definingClass == cls.type && ref.type == cls.type) {
                        facingEnumType = cls.type
                        backEnumFieldName = ref.name
                        break
                    }
                }
            }
        }
        if (facingEnumType != null && backEnumFieldName != null) {
            var recorderType: String? = null
            var recorderFacingField: String? = null
            classDefForEach { cls ->
                if (recorderType != null) return@classDefForEach
                val initMethod = cls.methods.firstOrNull { it.name == "<init>" && it.parameters.size == 1 } ?: return@classDefForEach
                val insns = initMethod.implementation?.instructions?.toList() ?: return@classDefForEach
                val isRoundRecorder = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is StringReference && ref.string.contains("maxDurationMs=60000")
                }
                if (!isRoundRecorder) return@classDefForEach
                val facingPut = insns.firstOrNull { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference && ref.definingClass == cls.type && ref.type == facingEnumType
                }
                if (facingPut != null) {
                    recorderType = cls.type
                    recorderFacingField = ((facingPut as ReferenceInstruction).reference as FieldReference).name
                }
            }
            if (recorderType != null && recorderFacingField != null) {
                val initMethod = mutableClassDefBy(recorderType!!).methods.firstOrNull { it.name == "<init>" && it.parameters.size == 1 }
                val insns = initMethod?.implementation?.instructions?.toList()
                if (initMethod != null && insns != null) {
                    val putIdx = insns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference && ref.definingClass == recorderType && ref.name == recorderFacingField
                    }
                    if (putIdx >= 0) {
                        val reg = (insns[putIdx] as TwoRegisterInstruction).registerA
                        if (reg in 0..15) {
                            initMethod.addInstructions(
                                putIdx + 1,
                                """
                                invoke-static {}, $HOOKS_CLASS->isRearCameraVideoNotes()Z
                                move-result v$reg
                                if-eqz v$reg, :vg_keep_cam_facing
                                sget-object v$reg, $facingEnumType->$backEnumFieldName:$facingEnumType
                                iput-object v$reg, p0, $recorderType->$recorderFacingField:$facingEnumType
                                :vg_keep_cam_facing
                                iget-object v$reg, p0, $recorderType->$recorderFacingField:$facingEnumType
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
        }


        // 19. Media: Save documents with original filename (FileLoader.getAttachFileName(String, TLObject))
        var fileLoaderType: String? = null
        var attachFileNameMethod: String? = null
        var docFileNameMethod: String? = null
        classDefForEach { cls ->
            if (fileLoaderType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                if (method.parameters.size != 2 ||
                    method.parameters[0].type != "Ljava/lang/String;" ||
                    method.parameters[1].type != "Lorg/telegram/tgnet/TLObject;" ||
                    method.returnType != "Ljava/lang/String;"
                ) {
                    return@firstOrNull false
                }
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                val hasDocCheck = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    insn.opcode == Opcode.INSTANCE_OF && ref is TypeReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Document;"
                }
                val hasDcId = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is FieldReference && ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Document;" && ref.name == "dc_id"
                }
                hasDocCheck && hasDcId
            } ?: return@classDefForEach
            val insns = m.implementation?.instructions?.toList() ?: return@classDefForEach
            val docNameCall = insns.firstOrNull { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference
                insn.opcode == Opcode.INVOKE_STATIC &&
                    ref is MethodReference &&
                    ref.definingClass == cls.type &&
                    ref.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC${'$'}Document;") &&
                    ref.returnType == "Ljava/lang/String;"
            } ?: return@classDefForEach
            fileLoaderType = cls.type
            attachFileNameMethod = m.name
            docFileNameMethod = ((docNameCall as ReferenceInstruction).reference as MethodReference).name
        }
        if (fileLoaderType != null && attachFileNameMethod != null && docFileNameMethod != null) {
            mutableClassDefBy(fileLoaderType!!).methods.firstOrNull {
                it.name == attachFileNameMethod &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "Ljava/lang/String;" &&
                    it.parameters[1].type == "Lorg/telegram/tgnet/TLObject;" &&
                    it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                instance-of v0, p1, Lorg/telegram/tgnet/TLRPC${'$'}Document;
                if-eqz v0, :vg_orig_fn_skip
                invoke-static {}, $HOOKS_CLASS->isOriginalFilename()Z
                move-result v0
                if-eqz v0, :vg_orig_fn_skip
                move-object v0, p1
                check-cast v0, Lorg/telegram/tgnet/TLRPC${'$'}Document;
                invoke-static {v0}, $fileLoaderType->$docFileNameMethod(Lorg/telegram/tgnet/TLRPC${'$'}Document;)Ljava/lang/String;
                move-result-object v1
                invoke-static {v0, v1}, $HOOKS_CLASS->resolveOriginalDocumentFileName(Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/String;
                move-result-object v0
                if-eqz v0, :vg_orig_fn_skip
                return-object v0
                :vg_orig_fn_skip
                nop
                """.trimIndent(),
            )
        }


        // 20. Media: Voice messages in full music player (FragmentContextView click listener + AudioPlayerAlert)
        var ctxClickType: String? = null
        var msgObjType: String? = null
        var isVoiceMethodName: String? = null
        var isMusicMethodName: String? = null
        var audioAlertType: String? = null
        classDefForEach { cls ->
            if (ctxClickType != null) return@classDefForEach
            if (!cls.interfaces.contains("Landroid/view/View${'$'}OnClickListener;")) return@classDefForEach
            val hasCtxField = cls.fields.any { it.type == "Lorg/telegram/ui/Components/FragmentContextView;" }
            if (!hasCtxField) return@classDefForEach
            val onClick = cls.methods.firstOrNull {
                it.name == "onClick" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/view/View;"
            } ?: return@classDefForEach
            val insns = onClick.implementation?.instructions?.toList() ?: return@classDefForEach
            for (i in 0 until insns.size - 10) {
                val ref = (insns[i] as? ReferenceInstruction)?.reference
                if (insns[i].opcode == Opcode.INVOKE_VIRTUAL &&
                    ref is MethodReference &&
                    ref.parameterTypes.isEmpty() &&
                    ref.returnType == "Z" &&
                    insns[i + 1].opcode == Opcode.MOVE_RESULT &&
                    insns[i + 2].opcode == Opcode.IF_EQZ
                ) {
                    // Check for LaunchActivity instance-of and AudioPlayerAlert new-instance right after
                    var foundLaunch = false
                    var foundAlert: String? = null
                    for (j in (i + 3) until minOf(insns.size, i + 16)) {
                        val jRef = (insns[j] as? ReferenceInstruction)?.reference
                        if (insns[j].opcode == Opcode.INSTANCE_OF && jRef is TypeReference && jRef.type == "Lorg/telegram/ui/LaunchActivity;") {
                            foundLaunch = true
                        }
                        if (foundLaunch && insns[j].opcode == Opcode.NEW_INSTANCE && jRef is TypeReference) {
                            foundAlert = jRef.type
                            break
                        }
                    }
                    if (foundLaunch && foundAlert != null) {
                        ctxClickType = cls.type
                        msgObjType = ref.definingClass
                        isMusicMethodName = ref.name
                        audioAlertType = foundAlert
                        break
                    }
                }
            }
        }
        if (ctxClickType != null && msgObjType != null && isMusicMethodName != null && audioAlertType != null) {
            // Find MessageObject.isVoice()Z cleanly via TL_documentAttributeAudio.voice
            classDefForEach { cls ->
                if (cls.type != msgObjType) return@classDefForEach
                val isVoiceDoc = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 1 || method.parameters[0].type != "Lorg/telegram/tgnet/TLRPC${'$'}Document;" || method.returnType != "Z") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val hasVoiceField = insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference && ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}DocumentAttribute;" && ref.name == "voice"
                    }
                    val hasXor = insns.any { it.opcode == Opcode.XOR_INT_2ADDR || it.opcode == Opcode.XOR_INT_LIT8 }
                    hasVoiceField && !hasXor
                }?.name ?: return@classDefForEach
                val isVoiceMsg = cls.methods.firstOrNull { method ->
                    if (method.parameters.size != 1 || method.parameters[0].type != "Lorg/telegram/tgnet/TLRPC${'$'}Message;" || method.returnType != "Z") {
                        return@firstOrNull false
                    }
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.definingClass == cls.type && ref.name == isVoiceDoc
                    }
                }?.name ?: return@classDefForEach
                isVoiceMethodName = cls.methods.firstOrNull { method ->
                    if (method.parameters.isNotEmpty() || method.returnType != "Z") return@firstOrNull false
                    val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.size <= 10 && insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.definingClass == cls.type && ref.name == isVoiceMsg
                    }
                }?.name
            }

            if (isVoiceMethodName != null) {
                // 20a. Hook FragmentContextView click listener so tapping a voice bar opens AudioPlayerAlert
                val onClick = mutableClassDefBy(ctxClickType!!).methods.firstOrNull {
                    it.name == "onClick" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/view/View;"
                }
                val clickInsns = onClick?.implementation?.instructions?.toList()
                if (onClick != null && clickInsns != null) {
                    val callIdx = clickInsns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        insn.opcode == Opcode.INVOKE_VIRTUAL &&
                            ref is MethodReference &&
                            ref.definingClass == msgObjType &&
                            ref.name == isMusicMethodName &&
                            ref.parameterTypes.isEmpty() &&
                            ref.returnType == "Z"
                    }
                    if (callIdx >= 0 && callIdx + 1 < clickInsns.size && clickInsns[callIdx + 1].opcode == Opcode.MOVE_RESULT) {
                        val objReg = (clickInsns[callIdx] as FiveRegisterInstruction).registerC
                        val resReg = (clickInsns[callIdx + 1] as OneRegisterInstruction).registerA
                        if (objReg in 0..15 && resReg in 0..15 && objReg != resReg) {
                            onClick.addInstructions(
                                callIdx + 2,
                                """
                                if-nez v$resReg, :vg_voice_click_skip
                                invoke-static {}, $HOOKS_CLASS->isVoiceInFullPlayer()Z
                                move-result v$resReg
                                if-eqz v$resReg, :vg_voice_click_skip
                                invoke-virtual {v$objReg}, $msgObjType->$isVoiceMethodName()Z
                                move-result v$resReg
                                :vg_voice_click_skip
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }

                // 20b. Hook AudioPlayerAlert so it does not auto-dismiss or skip UI updates for voice messages
                mutableClassDefBy(audioAlertType!!).methods.forEach { method ->
                    val insns = method.implementation?.instructions?.toList() ?: return@forEach
                    val targets = mutableListOf<Triple<Int, Int, Int>>() // (insertIdx, objReg, resReg)
                    for (i in 0 until insns.size - 1) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference
                        if (insns[i].opcode == Opcode.INVOKE_VIRTUAL &&
                            ref is MethodReference &&
                            ref.definingClass == msgObjType &&
                            ref.name == isMusicMethodName &&
                            ref.parameterTypes.isEmpty() &&
                            ref.returnType == "Z" &&
                            insns[i + 1].opcode == Opcode.MOVE_RESULT
                        ) {
                            val objReg = (insns[i] as FiveRegisterInstruction).registerC
                            val resReg = (insns[i + 1] as OneRegisterInstruction).registerA
                            if (resReg in 0..15) {
                                targets.add(Triple(i + 2, objReg, resReg))
                            }
                        }
                    }
                    for ((insertIdx, objReg, resReg) in targets.asReversed()) {
                        val lbl = ":vg_voice_alert_$insertIdx"
                        if (objReg in 0..15 && objReg != resReg) {
                            method.addInstructions(
                                insertIdx,
                                """
                                if-nez v$resReg, $lbl
                                invoke-static {}, $HOOKS_CLASS->isVoiceInFullPlayer()Z
                                move-result v$resReg
                                if-eqz v$resReg, $lbl
                                invoke-virtual {v$objReg}, $msgObjType->$isVoiceMethodName()Z
                                move-result v$resReg
                                $lbl
                                nop
                                """.trimIndent(),
                            )
                        } else {
                            method.addInstructions(
                                insertIdx,
                                """
                                if-nez v$resReg, $lbl
                                invoke-static {}, $HOOKS_CLASS->isVoiceInFullPlayer()Z
                                move-result v$resReg
                                $lbl
                                nop
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }
        }


        // 21. Media: Faster downloads 512 KB x 8 (FileLoadOperation.updateParams)
        var fileLoadOpType: String? = null
        var updateParamsMethodName: String? = null
        classDefForEach { cls ->
            if (fileLoadOpType != null) return@classDefForEach
            val hasDocCtor = cls.methods.any { ctor ->
                ctor.name == "<init>" &&
                    ctor.parameters.size == 2 &&
                    ctor.parameters[0].type == "Ljava/lang/Object;" &&
                    ctor.parameters[1].type == "Lorg/telegram/tgnet/TLRPC\$Document;"
            }
            if (!hasDocCtor) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                if (method.parameters.isNotEmpty() || method.returnType != "V") return@firstOrNull false
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                if (insns.size > 100) return@firstOrNull false
                var has128k = false
                var has512k = false
                var hasIputByte = false
                for (insn in insns) {
                    if (insn is WideLiteralInstruction) {
                        when (insn.wideLiteral) {
                            0x20000L -> has128k = true
                            0x80000L -> has512k = true
                        }
                    } else if (insn.opcode == Opcode.IPUT_BYTE) {
                        hasIputByte = true
                    }
                }
                has128k && has512k && hasIputByte
            }
            if (m != null) {
                fileLoadOpType = cls.type
                updateParamsMethodName = m.name
            }
        }
        if (fileLoadOpType != null && updateParamsMethodName != null) {
            val updMethod = mutableClassDefBy(fileLoadOpType!!).methods.firstOrNull {
                it.name == updateParamsMethodName && it.parameters.isEmpty() && it.returnType == "V"
            }
            val insns = updMethod?.implementation?.instructions?.toList()
            if (updMethod != null && insns != null) {
                val idx512k = insns.indexOfFirst { it is WideLiteralInstruction && it.wideLiteral == 0x80000L }
                if (idx512k > 2) {
                    for (i in (idx512k - 1) downTo maxOf(1, idx512k - 10)) {
                        if (insns[i].opcode == Opcode.IF_EQZ && insns[i - 1].opcode == Opcode.IGET_BOOLEAN) {
                            val reg = (insns[i] as OneRegisterInstruction).registerA
                            if (reg in 0..15) {
                                updMethod.addInstructions(
                                    i,
                                    """
                                    if-nez v$reg, :vg_fast_dl_skip
                                    invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->shouldUseFasterDownloads(Ljava/lang/Object;)Z
                                    move-result v$reg
                                    :vg_fast_dl_skip
                                    nop
                                    """.trimIndent(),
                                )
                            }
                            break
                        }
                    }
                }
            }
        }



        // 23. Media: Disable auto-next voice & round video message (MediaController.cleanupPlayer(Z, Z, Z, Z)V)
        // Filters ArrayList.indexOf(oldPlayingMessageObject) to -1 so BOTH voice and round video auto-advance stop
        // cleanly while preserving p3 (byVoiceEnd) for downstream raise-to-ear sensor cleanup.
        val mediaCtrlDef = classDefByOrNull("Lorg/telegram/messenger/MediaController;")
        if (mediaCtrlDef != null) {
            val cleanupMethod = mutableClassDefBy(mediaCtrlDef).methods.firstOrNull { method ->
                method.parameters.size == 4 &&
                    method.parameters[0].type == "Z" &&
                    method.parameters[1].type == "Z" &&
                    method.parameters[2].type == "Z" &&
                    method.parameters[3].type == "Z" &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference &&
                            ref.definingClass == "Ljava/util/ArrayList;" &&
                            ref.name == "indexOf"
                    } == true
            }
            val cleanupInsns = cleanupMethod?.implementation?.instructions?.toList()
            if (cleanupMethod != null && cleanupInsns != null) {
                var hookedAutoNext = false
                for (i in 0 until cleanupInsns.size - 1) {
                    val ref = (cleanupInsns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.definingClass == "Ljava/util/ArrayList;" && ref.name == "indexOf" &&
                        cleanupInsns[i + 1].opcode == Opcode.MOVE_RESULT
                    ) {
                        val resReg = (cleanupInsns[i + 1] as OneRegisterInstruction).registerA
                        cleanupMethod.addInstructions(
                            i + 2,
                            """
                            invoke-static {v$resReg}, $HOOKS_CLASS->filterAutoNextIndex(I)I
                            move-result v$resReg
                            """.trimIndent(),
                        )
                        hookedAutoNext = true
                        break
                    }
                }
                if (!hookedAutoNext) {
                    cleanupMethod.addInstructions(
                        0,
                        """
                        if-eqz p3, :vg_keep_voice_next
                        invoke-static {}, $HOOKS_CLASS->shouldDisableAutoNextVoice()Z
                        move-result v0
                        if-eqz v0, :vg_keep_voice_next
                        const/4 v0, 0x0
                        move/from16 p3, v0
                        :vg_keep_voice_next
                        nop
                        """.trimIndent(),
                    )
                }
            }
        }


        // 29. Media: Photo HD default (SharedConfig.photoHighQualityDefault -> 2560px + higher JPEG quality)
        var sharedConfigHdType: String? = null
        var sharedConfigLoadMethod: String? = null
        var photoHdFieldName: String? = null
        classDefForEach { cls ->
            if (sharedConfigHdType != null) return@classDefForEach
            val m = cls.methods.firstOrNull { method ->
                method.parameters.isEmpty() &&
                    method.returnType == "V" &&
                    method.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "photoHighQualityDefault"
                    } == true
            }
            if (m != null) {
                sharedConfigHdType = cls.type
                sharedConfigLoadMethod = m.name
            }
        }
        if (sharedConfigHdType != null && sharedConfigLoadMethod != null) {
            val loadM = mutableClassDefBy(sharedConfigHdType!!).methods.firstOrNull {
                it.name == sharedConfigLoadMethod && it.parameters.isEmpty() && it.returnType == "V"
            }
            val insns = loadM?.implementation?.instructions?.toList()
            if (loadM != null && insns != null) {
                val strIdx = insns.indexOfFirst { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "photoHighQualityDefault"
                }
                if (strIdx >= 0) {
                    for (i in (strIdx + 1) until minOf(insns.size, strIdx + 8)) {
                        if (insns[i].opcode == Opcode.SPUT_BOOLEAN) {
                            val ref = (insns[i] as ReferenceInstruction).reference as? FieldReference
                            val reg = (insns[i] as OneRegisterInstruction).registerA
                            if (ref != null && ref.definingClass == sharedConfigHdType && reg in 0..15) {
                                photoHdFieldName = ref.name
                                loadM.addInstructions(
                                    i,
                                    """
                                    if-nez v$reg, :vg_keep_hd_photo
                                    invoke-static {}, $HOOKS_CLASS->isPhotoHdDefault()Z
                                    move-result v$reg
                                    :vg_keep_hd_photo
                                    nop
                                    """.trimIndent(),
                                )
                            }
                            break
                        }
                    }
                }
            }
            if (photoHdFieldName != null) {
                val scJavaClass = sharedConfigHdType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
                mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                    it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    const-string v0, "$scJavaClass"
                    const-string v1, "$photoHdFieldName"
                    invoke-static {v0, v1}, $HOOKS_CLASS->registerPhotoHdField(Ljava/lang/String;Ljava/lang/String;)V
                    """.trimIndent(),
                )
            }
        }


        // 31. Media: Per-chat auto-download whitelist override (DownloadController.canDownloadMedia)
        var downloadCtrlType: String? = null
        var canDlMsgObjMethod: String? = null
        var canDlMsgObjParamType: String? = null
        var msgObjMessageField: String? = null
        var canDlMessageMethod: String? = null
        classDefForEach { cls ->
            if (downloadCtrlType != null) return@classDefForEach
            val hasMobilePreset = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "mobilePreset"
                } == true
            }
            if (!hasMobilePreset) return@classDefForEach
            val mMsg = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                    m.returnType == "I" &&
                    (m.implementation?.instructions?.count() ?: 0) > 100
            } ?: return@classDefForEach
            val mObj = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type.startsWith("L") &&
                    m.parameters[0].type != "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                    m.returnType == "I" &&
                    (m.implementation?.instructions?.count() ?: 0) > 100 &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is FieldReference && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;"
                    } == true
            } ?: return@classDefForEach
            val fldRef = mObj.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference
                if (ref is FieldReference && ref.definingClass == mObj.parameters[0].type && ref.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;") {
                    ref.name
                } else {
                    null
                }
            } ?: return@classDefForEach

            downloadCtrlType = cls.type
            canDlMessageMethod = mMsg.name
            canDlMsgObjMethod = mObj.name
            canDlMsgObjParamType = mObj.parameters[0].type
            msgObjMessageField = fldRef
        }
        if (downloadCtrlType != null && canDlMessageMethod != null && canDlMsgObjMethod != null && canDlMsgObjParamType != null && msgObjMessageField != null) {
            val dlCls = mutableClassDefBy(downloadCtrlType!!)
            dlCls.methods.firstOrNull {
                it.name == canDlMessageMethod &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                    it.returnType == "I"
            }?.addInstructions(
                0,
                """
                invoke-static {p1}, $HOOKS_CLASS->shouldForceAutoDownloadMedia(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :vg_autodl_msg_skip
                const/4 v0, 0x1
                return v0
                :vg_autodl_msg_skip
                nop
                """.trimIndent(),
            )
            dlCls.methods.firstOrNull {
                it.name == canDlMsgObjMethod &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == canDlMsgObjParamType &&
                    it.returnType == "I"
            }?.addInstructions(
                0,
                """
                if-eqz p1, :vg_autodl_obj_skip
                iget-object v0, p1, $canDlMsgObjParamType->$msgObjMessageField:Lorg/telegram/tgnet/TLRPC${'$'}Message;
                invoke-static {v0}, $HOOKS_CLASS->shouldForceAutoDownloadMedia(Ljava/lang/Object;)Z
                move-result v0
                if-eqz v0, :vg_autodl_obj_skip
                const/4 v0, 0x1
                return v0
                :vg_autodl_obj_skip
                nop
                """.trimIndent(),
            )
        }



        // 36. Media: Default Video Quality selector (VideoPlayer.j0 / Quality)
        var vqPlayerType: String? = null
        var vqQualityType: String? = null
        var vqPrepareName: String? = null
        classDefForEach { cls ->
            if (vqPlayerType != null) return@classDefForEach
            val hasGetQualities = cls.methods.any { m ->
                m.parameters.size == 5 &&
                    m.parameters[0].type == "I" &&
                    m.parameters[1].type == "Lorg/telegram/tgnet/TLRPC\$Document;" &&
                    m.parameters[2].type == "Ljava/util/ArrayList;" &&
                    m.parameters[3].type == "I" &&
                    m.parameters[4].type == "Z" &&
                    m.returnType == "Ljava/util/ArrayList;"
            }
            if (!hasGetQualities) return@classDefForEach
            val prepM = cls.methods.firstOrNull { m ->
                m.parameters.size == 2 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type.startsWith("L") &&
                    !m.parameters[1].type.startsWith("Ljava/") &&
                    !m.parameters[1].type.startsWith("Landroid/") &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "hls"
                    } == true
            }
            if (prepM != null) {
                vqPlayerType = cls.type
                vqQualityType = prepM.parameters[1].type
                vqPrepareName = prepM.name
            }
        }
        if (vqPlayerType != null && vqQualityType != null && vqPrepareName != null) {
            val qDef = classDefByOrNull(vqQualityType!!)
            val qOrig = qDef?.fields?.firstOrNull { it.type == "Z" }?.name ?: ""
            val qInts = qDef?.fields?.filter { it.type == "I" }?.map { it.name } ?: emptyList()
            val qW = qInts.getOrNull(0) ?: ""
            val qH = qInts.getOrNull(1) ?: ""
            val qUris = qDef?.fields?.firstOrNull { it.type == "Ljava/util/ArrayList;" }?.name ?: ""
            val packedVq = "$qOrig|$qW|$qH|$qUris"

            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedVq"
                invoke-static {v0}, $HOOKS_CLASS->registerVideoQualityBridge(Ljava/lang/String;)V
                """.trimIndent(),
            )

            mutableClassDefBy(vqPlayerType!!).methods.firstOrNull {
                it.name == vqPrepareName &&
                    it.parameters.size == 2 &&
                    it.parameters[0].type == "Ljava/util/ArrayList;" &&
                    it.parameters[1].type == vqQualityType &&
                    it.returnType == "V"
            }?.addInstructions(
                0,
                """
                invoke-static {p1, p2}, $HOOKS_CLASS->resolveDefaultVideoQuality(Ljava/util/ArrayList;Ljava/lang/Object;)Ljava/lang/Object;
                move-result-object p2
                check-cast p2, $vqQualityType
                """.trimIndent(),
            )
        }

        // Fix dark/invisible checkmark inside PhotoViewer's dark #1C1C1C video quality popup menu
        val pvDef = classDefByOrNull("Lorg/telegram/ui/PhotoViewer;")
        if (pvDef != null) {
            val mPv = mutableClassDefBy(pvDef)
            for (m in mPv.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                val hasRateStr = insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is StringReference && ref.string == "/s)"
                }
                if (!hasRateStr) continue
                for (k in insns.indices) {
                    val ref = (insns[k] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.name == "setChecked" && ref.parameterTypes == listOf("Z") && ref.returnType == "V") {
                        var hasWhiteColor = false
                        for (j in k + 1 until minOf(k + 5, insns.size)) {
                            val lit = (insns[j] as? com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction)?.narrowLiteral
                            if (lit == -0x50506) {
                                hasWhiteColor = true
                                break
                            }
                        }
                        if (hasWhiteColor) {
                            val itemReg = (insns[k] as? FiveRegisterInstruction)?.registerC ?: -1
                            if (itemReg in 0..15) {
                                m.addInstructions(
                                    k + 1,
                                    "invoke-static {v$itemReg}, $HOOKS_CLASS->fixQualityMenuCheckColor(Landroid/view/View;)V",
                                )
                            }
                            break
                        }
                    }
                }
                break
            }
        }


        // 42. Media (QoL Pack #1): Hide camera tile in attachment gallery (ChatAttachAlertPhotoLayout.<init>)
        var camTileHookStatus = "miss"
        val photoLayoutDef = classDefByOrNull("Lorg/telegram/ui/Components/ChatAttachAlertPhotoLayout;")
        if (photoLayoutDef != null) {
            val mPhotoLayout = mutableClassDefBy(photoLayoutDef)
            val ctor = mPhotoLayout.methods.firstOrNull {
                it.name == "<init>" &&
                    it.parameters.size == 5 &&
                    it.parameters[1].type == "Landroid/content/Context;" &&
                    it.parameters[2].type == "Z" &&
                    it.parameters[3].type == "Z"
            }
            if (ctor != null) {
                ctor.addInstructions(
                    0,
                    """
                    invoke-static {}, $INPUT_TOOLS_CLASS->shouldHideCameraTile()Z
                    move-result v0
                    if-eqz v0, :vg_keep_cam_tile
                    const/4 v0, 0x0
                    move/from16 p4, v0
                    :vg_keep_cam_tile
                    """.trimIndent(),
                )
                camTileHookStatus = "ok"
            }
        }


        // 43. Media & Audio Enhancer: PhotoViewer$WindowView volume button control + structural VideoPlayer bridge
        var pvWindowViewType: String? = null
        var pvWindowViewFieldName: String? = null
        var pvVideoPlayerFieldName = ""
        var vpType = ""
        var vpSetVolumeName = ""
        var vpIsPlayingName = ""
        var volKeyHookStatus = "miss"

        classDefForEach { cls ->
            if (pvWindowViewType != null) return@classDefForEach
            if (cls.superclass != "Landroid/widget/FrameLayout;") return@classDefForEach
            val pvField = cls.fields.firstOrNull { it.type == "Lorg/telegram/ui/PhotoViewer;" } ?: return@classDefForEach
            val dke = cls.methods.firstOrNull { m ->
                m.name == "dispatchKeyEvent" &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/view/KeyEvent;" &&
                    m.returnType == "Z"
            } ?: return@classDefForEach
            val dInsns = dke.implementation?.instructions?.toList() ?: return@classDefForEach
            var hasVolUp = false
            var hasVolDown = false
            var foundVpField = ""
            var foundVpType = ""
            var foundSetVol = ""
            for (insn in dInsns) {
                val lit = (insn as? NarrowLiteralInstruction)?.narrowLiteral
                if (lit == 0x18) hasVolUp = true
                if (lit == 0x19) hasVolDown = true
                val ref = (insn as? ReferenceInstruction)?.reference
                if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference &&
                    ref.definingClass == "Lorg/telegram/ui/PhotoViewer;" &&
                    ref.type.startsWith("L") &&
                    !ref.type.startsWith("Ljava/") &&
                    !ref.type.startsWith("Landroid/") &&
                    !ref.type.startsWith("Lorg/telegram/")
                ) {
                    foundVpField = ref.name
                    foundVpType = ref.type
                }
                if (ref is MethodReference &&
                    foundVpType.isNotEmpty() &&
                    ref.definingClass == foundVpType &&
                    ref.parameterTypes == listOf("F") &&
                    ref.returnType == "V"
                ) {
                    foundSetVol = ref.name
                }
            }
            if (hasVolUp && hasVolDown && foundVpField.isNotEmpty() && foundVpType.isNotEmpty() && foundSetVol.isNotEmpty()) {
                pvWindowViewType = cls.type
                pvWindowViewFieldName = pvField.name
                pvVideoPlayerFieldName = foundVpField
                vpType = foundVpType
                vpSetVolumeName = foundSetVol
            }
        }

        var exoMuteHookStatus = "miss"
        if (vpType.isNotEmpty()) {
            val vpDef = classDefByOrNull(vpType)
            if (vpDef != null) {
                vpIsPlayingName = vpDef.methods.firstOrNull { m ->
                    m.parameters.isEmpty() && m.returnType == "Z" &&
                        (m.accessFlags and AccessFlags.STATIC.value) == 0
                }?.name ?: ""

                // Discover ExoPlayer field type from setVolume(F)V (A0)
                val setVolDef = vpDef.methods.firstOrNull { m ->
                    m.name == vpSetVolumeName && m.parameters.size == 1 && m.parameters[0].type == "F" && m.returnType == "V"
                }
                val exoFieldType = setVolDef?.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    val r = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (insn.opcode == Opcode.IGET_OBJECT && r != null && r.definingClass == vpType) r.type else null
                } ?: ""

                val mVp = mutableClassDefBy(vpDef)
                var hookedSetVol = false
                var hookedSetMute = false
                var hookedEnsure = false

                // Hook setVolume(F)V at index 0 to filter auto-unmute while muted by keep_videos_muted
                mVp.methods.firstOrNull { m ->
                    m.name == vpSetVolumeName && m.parameters.size == 1 && m.parameters[0].type == "F" && m.returnType == "V"
                }?.let { mSetVol ->
                    mSetVol.addInstructions(
                        0,
                        """
                        invoke-static {p0, p1}, $MEDIA_TOOLS_CLASS->filterVideoPlayerVolume(Ljava/lang/Object;F)F
                        move-result p1
                        """.trimIndent(),
                    )
                    hookedSetVol = true
                }

                // Hook setMute(Z)V (unique (Z)V referencing 0x3f800000 / 1.0f) at index 0
                mVp.methods.firstOrNull { m ->
                    m.parameters.size == 1 && m.parameters[0].type == "Z" && m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            (insn as? NarrowLiteralInstruction)?.narrowLiteral == 0x3f800000
                        } == true
                }?.let { mSetMute ->
                    mSetMute.addInstructions(
                        0,
                        """
                        invoke-static {p0, p1}, $MEDIA_TOOLS_CLASS->filterVideoPlayerMute(Ljava/lang/Object;Z)Z
                        move-result p1
                        """.trimIndent(),
                    )
                    hookedSetMute = true
                }

                // Hook ensurePlayerCreated()V (unique ()V referencing 0x8980000) right after ExoPlayer field assignment
                if (exoFieldType.isNotEmpty()) {
                    mVp.methods.firstOrNull { m ->
                        m.parameters.isEmpty() && m.returnType == "V" &&
                            m.implementation?.instructions?.any { insn ->
                                (insn as? NarrowLiteralInstruction)?.narrowLiteral == 0x8980000
                            } == true
                    }?.let { mEnsure ->
                        val eInsns = mEnsure.implementation?.instructions?.toList().orEmpty()
                        val iputIndices = eInsns.indices.filter { idx ->
                            val insn = eInsns[idx]
                            val r = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            insn.opcode == Opcode.IPUT_OBJECT && r != null && r.definingClass == vpType && r.type == exoFieldType
                        }
                        for (idx in iputIndices.reversed()) {
                            mEnsure.addInstructions(
                                idx + 1,
                                "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onVideoPlayerExoCreated(Ljava/lang/Object;)V",
                            )
                        }
                        if (iputIndices.isNotEmpty()) hookedEnsure = true
                    }
                }

                exoMuteHookStatus = if (hookedSetVol && hookedSetMute && hookedEnsure) "ok" else "part($hookedSetVol/$hookedSetMute/$hookedEnsure)"
            }
        }

        if (pvWindowViewType != null && pvWindowViewFieldName != null) {
            mutableClassDefBy(pvWindowViewType!!).methods.firstOrNull { m ->
                m.name == "dispatchKeyEvent" &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/view/KeyEvent;" &&
                    m.returnType == "Z"
            }?.let { mDke ->
                mDke.addInstructions(
                    0,
                    """
                    iget-object v0, p0, $pvWindowViewType->$pvWindowViewFieldName:Lorg/telegram/ui/PhotoViewer;
                    invoke-static {v0, p1}, $MEDIA_TOOLS_CLASS->onPhotoViewerDispatchKeyEvent(Ljava/lang/Object;Landroid/view/KeyEvent;)Z
                    move-result v0
                    if-eqz v0, :vg_pv_key_orig
                    const/4 v0, 0x1
                    return v0
                    :vg_pv_key_orig
                    nop
                    """.trimIndent(),
                )
                volKeyHookStatus = "ok"
            }
        }

        // 44. Media & Audio Enhancer: Start videos muted in PhotoViewer.preparePlayer
        var keepMutedHookStatus = "miss"
        val pvClsDef = classDefByOrNull("Lorg/telegram/ui/PhotoViewer;")
        if (pvClsDef != null) {
            val mPvCls = mutableClassDefBy(pvClsDef)
            val prepPlayerM = mPvCls.methods.firstOrNull { m ->
                m.returnType == "V" &&
                    m.parameters.size >= 4 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type == "Landroid/net/Uri;" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "Z"
            }
            if (prepPlayerM != null) {
                val pInsns = prepPlayerM.implementation?.instructions?.toList().orEmpty()
                val lastRetIdx = pInsns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
                if (lastRetIdx >= 0) {
                    prepPlayerM.addInstructions(
                        lastRetIdx,
                        "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onPhotoViewerPrepared(Ljava/lang/Object;)V",
                    )
                    keepMutedHookStatus = "ok"
                }
            }
        }

        // 45. Media & Audio Enhancer: Auto-pause video & video notes on LaunchActivity.onPause()
        var pvHasInstanceName = ""
        var pvGetInstanceName = ""
        var pvIsVisibleName = ""
        var pvOnStopName = ""
        var pvPauseVideoName = ""
        var bgPauseHookStatus = "miss"

        val laDef = classDefByOrNull("Lorg/telegram/ui/LaunchActivity;")
        if (laDef != null) {
            // Discover PhotoViewer static/virtual lifecycle methods structurally from LaunchActivity.onStop()
            val onStopM = laDef.methods.firstOrNull {
                it.name == "onStop" && it.parameters.isEmpty() && it.returnType == "V"
            }
            onStopM?.implementation?.instructions?.forEach { insn ->
                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@forEach
                if (ref.definingClass != "Lorg/telegram/ui/PhotoViewer;") return@forEach
                when {
                    insn.opcode == Opcode.INVOKE_STATIC && ref.parameterTypes.isEmpty() && ref.returnType == "Z" && pvHasInstanceName.isEmpty() ->
                        pvHasInstanceName = ref.name
                    insn.opcode == Opcode.INVOKE_STATIC && ref.parameterTypes.isEmpty() && ref.returnType == "Lorg/telegram/ui/PhotoViewer;" && pvGetInstanceName.isEmpty() ->
                        pvGetInstanceName = ref.name
                    insn.opcode == Opcode.INVOKE_VIRTUAL && ref.parameterTypes.isEmpty() && ref.returnType == "Z" && pvIsVisibleName.isEmpty() ->
                        pvIsVisibleName = ref.name
                    insn.opcode == Opcode.INVOKE_VIRTUAL && ref.parameterTypes.isEmpty() && ref.returnType == "V" && pvOnStopName.isEmpty() ->
                        pvOnStopName = ref.name
                }
            }

            if (pvOnStopName.isNotEmpty() && pvClsDef != null) {
                val pvOnStopM = pvClsDef.methods.firstOrNull {
                    it.name == pvOnStopName && it.parameters.isEmpty() && it.returnType == "V"
                }
                pvOnStopM?.implementation?.instructions?.forEach { insn ->
                    if (pvPauseVideoName.isNotEmpty()) return@forEach
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: return@forEach
                    if (insn.opcode == Opcode.INVOKE_VIRTUAL &&
                        ref.definingClass == "Lorg/telegram/ui/PhotoViewer;" &&
                        ref.parameterTypes.isEmpty() &&
                        ref.returnType == "V"
                    ) {
                        pvPauseVideoName = ref.name
                    }
                }
            }

            val mLa = mutableClassDefBy(laDef)
            val onPauseM = mLa.methods.firstOrNull {
                it.name == "onPause" && it.parameters.isEmpty() && it.returnType == "V"
            }
            if (onPauseM != null) {
                val pInsns = onPauseM.implementation?.instructions?.toList().orEmpty()
                val superIdx = pInsns.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
                val insertAt = if (superIdx >= 0) superIdx + 1 else 0
                onPauseM.addInstructions(
                    insertAt,
                    "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onLaunchActivityPause(Landroid/app/Activity;)V",
                )
                bgPauseHookStatus = "ok"
            }
        }

        // 46. Media & Audio Enhancer: Locked-screen voice/video-note guard + MediaController/MessageObject bridge
        var mcGetInstanceName = ""
        var mcPauseMessageName = ""
        var mcPlayingMsgFieldName = ""
        var msgObjBridgeType = msgObjType ?: ""
        var msgIsVoiceBridgeName = isVoiceMethodName ?: ""
        var msgIsRoundVideoBridgeName = ""

        val mcClsDef = classDefByOrNull("Lorg/telegram/messenger/MediaController;")
        if (mcClsDef != null) {
            mcGetInstanceName = mcClsDef.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                    m.parameters.isEmpty() &&
                    m.returnType == "Lorg/telegram/messenger/MediaController;"
            }?.name ?: ""

            if (msgObjBridgeType.isEmpty()) {
                val playCandidate = mcClsDef.methods.filter { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 1 &&
                        m.returnType == "Z" &&
                        m.parameters[0].type.startsWith("L") &&
                        !m.parameters[0].type.startsWith("Ljava/") &&
                        !m.parameters[0].type.startsWith("Landroid/") &&
                        !m.parameters[0].type.startsWith("Lorg/telegram/")
                }.maxByOrNull { it.implementation?.instructions?.count() ?: 0 }
                if (playCandidate != null) {
                    msgObjBridgeType = playCandidate.parameters[0].type
                }
            }

            if (msgObjBridgeType.isNotEmpty()) {
                // Find pauseMessage(MessageObject, boolean)Z and playingMessageObject field
                val pauseMsgM = mcClsDef.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 2 &&
                        m.parameters[0].type == msgObjBridgeType &&
                        m.parameters[1].type == "Z" &&
                        m.returnType == "Z"
                }
                if (pauseMsgM != null) {
                    mcPauseMessageName = pauseMsgM.name
                    pauseMsgM.implementation?.instructions?.forEach { insn ->
                        if (mcPlayingMsgFieldName.isNotEmpty()) return@forEach
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: return@forEach
                        if (insn.opcode == Opcode.IGET_OBJECT &&
                            ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                            ref.type == msgObjBridgeType
                        ) {
                            mcPlayingMsgFieldName = ref.name
                        }
                    }
                }

                // Resolve MessageObject.isRoundVideo()Z structurally:
                // static (TLRPC$Document)Z with "video/mp4" + round_message:Z -> static (TLRPC$Message)Z -> instance ()Z
                val msgDef = classDefByOrNull(msgObjBridgeType)
                if (msgDef != null) {
                    val docRoundName = msgDef.methods.firstOrNull { m ->
                        (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                            m.parameters.size == 1 &&
                            m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC\$Document;" &&
                            m.returnType == "Z" &&
                            m.implementation?.instructions?.any { insn ->
                                val r = (insn as? ReferenceInstruction)?.reference
                                r is FieldReference && r.name == "round_message" && r.type == "Z"
                            } == true &&
                            m.implementation?.instructions?.any { insn ->
                                val r = (insn as? ReferenceInstruction)?.reference
                                r is StringReference && r.string == "video/mp4"
                            } == true
                    }?.name

                    val msgRoundName = if (docRoundName != null) {
                        msgDef.methods.firstOrNull { m ->
                            (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                                m.parameters.size == 1 &&
                                m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC\$Message;" &&
                                m.returnType == "Z" &&
                                m.implementation?.instructions?.any { insn ->
                                    val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                    r != null && r.definingClass == msgObjBridgeType && r.name == docRoundName
                                } == true
                        }?.name
                    } else null

                    if (msgRoundName != null) {
                        msgIsRoundVideoBridgeName = msgDef.methods.firstOrNull { m ->
                            (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                                m.parameters.isEmpty() &&
                                m.returnType == "Z" &&
                                m.implementation?.instructions?.any { insn ->
                                    val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                    r != null && r.definingClass == msgObjBridgeType && r.name == msgRoundName
                                } == true
                        }?.name ?: ""
                    }
                }

            }
        }

        val vpJavaClass = vpType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val msgObjJavaClass = msgObjBridgeType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val mediaStatus = "mute=$keepMutedHookStatus,exo=$exoMuteHookStatus,vol=$volKeyHookStatus,bgPause=$bgPauseHookStatus,cam=$camTileHookStatus"
        val packedMediaBridge = listOf(
            mediaStatus,
            pvHasInstanceName,
            pvGetInstanceName,
            pvIsVisibleName,
            pvPauseVideoName,
            pvVideoPlayerFieldName,
            vpJavaClass,
            vpSetVolumeName,
            vpIsPlayingName,
            mcGetInstanceName,
            mcPauseMessageName,
            mcPlayingMsgFieldName,
            msgObjJavaClass,
            msgIsVoiceBridgeName,
            msgIsRoundVideoBridgeName,
        ).joinToString("|")

        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            """
            const-string v0, "$packedMediaBridge"
            invoke-static {v0}, $MEDIA_TOOLS_CLASS->registerMediaBridge(Ljava/lang/String;)V
            """.trimIndent(),
        )

        // 47. Media Stage 2: Detailed Download Diagnostics (FileLoadOperation)
        var flDcIdField = ""
        var flTotalBytesField = ""
        var flChunkSizeField = ""
        var flMaxReqField = ""
        var dlDiagStatus = "miss"

        if (fileLoadOpType != null && updateParamsMethodName != null) {
            val flDef = classDefByOrNull(fileLoadOpType)
            if (flDef != null) {
                // Discover dc_id (I) and totalBytesCount (J) from <init>(Object, TLRPC$Document)
                val docCtor = flDef.methods.firstOrNull { m ->
                    m.name == "<init>" &&
                        m.parameters.size == 2 &&
                        m.parameters[1].type == "Lorg/telegram/tgnet/TLRPC\$Document;"
                }
                val ctorInsns = docCtor?.implementation?.instructions?.toList().orEmpty()
                for (i in ctorInsns.indices) {
                    val ref = (ctorInsns[i] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (ref.definingClass == "Lorg/telegram/tgnet/TLRPC\$Document;" && ref.name == "dc_id" && flDcIdField.isEmpty()) {
                        for (j in (i + 1) until minOf(ctorInsns.size, i + 6)) {
                            val r2 = (ctorInsns[j] as? ReferenceInstruction)?.reference as? FieldReference
                            if (ctorInsns[j].opcode == Opcode.IPUT && r2 != null && r2.definingClass == fileLoadOpType && r2.type == "I") {
                                flDcIdField = r2.name
                                break
                            }
                        }
                    }
                    if (ref.definingClass == "Lorg/telegram/tgnet/TLRPC\$Document;" && ref.name == "size" && flTotalBytesField.isEmpty()) {
                        for (j in (i + 1) until minOf(ctorInsns.size, i + 6)) {
                            val r2 = (ctorInsns[j] as? ReferenceInstruction)?.reference as? FieldReference
                            if (ctorInsns[j].opcode == Opcode.IPUT_WIDE && r2 != null && r2.definingClass == fileLoadOpType && r2.type == "J") {
                                flTotalBytesField = r2.name
                                break
                            }
                        }
                    }
                }

                // Discover chunkSize (I) and maxDownloadRequests (B) from updateParams()V around 0x80000L
                val updDef = flDef.methods.firstOrNull {
                    it.name == updateParamsMethodName && it.parameters.isEmpty() && it.returnType == "V"
                }
                val updInsns = updDef?.implementation?.instructions?.toList().orEmpty()
                val idx512 = updInsns.indexOfFirst { it is WideLiteralInstruction && it.wideLiteral == 0x80000L }
                if (idx512 >= 0) {
                    for (j in (idx512 + 1) until minOf(updInsns.size, idx512 + 10)) {
                        val r2 = (updInsns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (updInsns[j].opcode == Opcode.IPUT && r2.definingClass == fileLoadOpType && r2.type == "I" && flChunkSizeField.isEmpty()) {
                            flChunkSizeField = r2.name
                        } else if (updInsns[j].opcode == Opcode.IPUT_BYTE && r2.definingClass == fileLoadOpType && r2.type == "B" && flMaxReqField.isEmpty()) {
                            flMaxReqField = r2.name
                            break
                        }
                    }
                }

                val mFl = mutableClassDefBy(flDef)
                var hookedParams = false
                var hookedStart = false
                var hookedChunk = false
                var hookedPause = false
                var hookedFinish = false
                var hookedFail = false

                // 47a. updateParams()V -> onDownloadParams before every return-void
                mFl.methods.firstOrNull {
                    it.name == updateParamsMethodName && it.parameters.isEmpty() && it.returnType == "V"
                }?.let { mUpd ->
                    val insns = mUpd.implementation?.instructions?.toList().orEmpty()
                    val rets = insns.indices.filter { insns[it].opcode == Opcode.RETURN_VOID }
                    for (idx in rets.reversed()) {
                        mUpd.addInstructions(
                            idx,
                            "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onDownloadParams(Ljava/lang/Object;)V",
                        )
                    }
                    if (rets.isNotEmpty()) hookedParams = true
                }

                // 47b. start()V (largest ()V method in FileLoadOperation) -> onDownloadStart at index 0
                mFl.methods.filter {
                    (it.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        it.parameters.isEmpty() &&
                        it.returnType == "V" &&
                        it.name != updateParamsMethodName
                }.maxByOrNull { it.implementation?.instructions?.count() ?: 0 }?.let { mStart ->
                    if ((mStart.implementation?.instructions?.count() ?: 0) > 200) {
                        mStart.addInstructions(
                            0,
                            "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onDownloadStart(Ljava/lang/Object;)V",
                        )
                        hookedStart = true
                    }
                }

                // 47c. processRequestResult(req, TL_error)Z -> onDownloadChunkResult(p0, p2) at index 0
                mFl.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 2 &&
                        m.parameters[1].type == "Lorg/telegram/tgnet/TLRPC\$TL_error;" &&
                        m.returnType == "Z"
                }?.let { mChunk ->
                    mChunk.addInstructions(
                        0,
                        """
                        move-object/from16 v0, p0
                        move-object/from16 v1, p2
                        invoke-static {v0, v1}, $MEDIA_TOOLS_CLASS->onDownloadChunkResult(Ljava/lang/Object;Ljava/lang/Object;)V
                        """.trimIndent(),
                    )
                    hookedChunk = true
                }

                // 47d. pause()V (short ()V setting a boolean field = true and posting to Utilities.d) -> onDownloadPause at index 0
                mFl.methods.firstOrNull { m ->
                    if ((m.accessFlags and AccessFlags.STATIC.value) != 0 || m.parameters.isNotEmpty() || m.returnType != "V") {
                        return@firstOrNull false
                    }
                    val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    insns.size in 8..40 &&
                        insns.any { it.opcode == Opcode.IPUT_BOOLEAN } &&
                        insns.any { insn ->
                            val r = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            r != null && r.definingClass == "Lorg/telegram/messenger/Utilities;"
                        }
                }?.let { mPause ->
                    mPause.addInstructions(
                        0,
                        "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onDownloadPause(Ljava/lang/Object;)V",
                    )
                    hookedPause = true
                }

                // 47e. onFinishLoadingFile(ZZ)V -> onDownloadFinished(p0, "done", 0) at index 0
                mFl.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 2 &&
                        m.parameters[0].type == "Z" &&
                        m.parameters[1].type == "Z" &&
                        m.returnType == "V"
                }?.let { mDone ->
                    mDone.addInstructions(
                        0,
                        """
                        move-object/from16 v0, p0
                        const-string v1, "done"
                        const/4 v2, 0x0
                        invoke-static {v0, v1, v2}, $MEDIA_TOOLS_CLASS->onDownloadFinished(Ljava/lang/Object;Ljava/lang/String;I)V
                        """.trimIndent(),
                    )
                    hookedFinish = true
                }

                // 47f. onFail(IZ)V -> onDownloadFinished(p0, "fail", p1) at index 0
                mFl.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 2 &&
                        m.parameters[0].type == "I" &&
                        m.parameters[1].type == "Z" &&
                        m.returnType == "V"
                }?.let { mFail ->
                    mFail.addInstructions(
                        0,
                        """
                        move-object/from16 v0, p0
                        const-string v1, "fail"
                        move/from16 v2, p1
                        invoke-static {v0, v1, v2}, $MEDIA_TOOLS_CLASS->onDownloadFinished(Ljava/lang/Object;Ljava/lang/String;I)V
                        """.trimIndent(),
                    )
                    hookedFail = true
                }

                dlDiagStatus = if (hookedParams && hookedStart && hookedChunk && hookedFinish && hookedFail) {
                    if (hookedPause) "ok" else "ok(noPause)"
                } else {
                    "part($hookedParams/$hookedStart/$hookedChunk/$hookedPause/$hookedFinish/$hookedFail)"
                }
            }
        }

        // 48. Media Stage 2: Unified Enhanced Media Send Menu (Gallery + PhotoViewer + SendMessagesHelper)
        var pvIsVideoField = ""
        var pvSendPressedName = ""
        var ioType = ""
        var ioPvAddItemName = ""
        var ioGalAddItemName = ""
        var ioDismissName = ""

        var caType = ""
        var caPhotoLayoutField = ""
        var caSendPressedName = ""
        var caSendPopupField = ""
        var plSelectedPhotosField = ""
        var plMenuClickName = ""
        var plUncompItemField = ""
        var plSpoilerItemField = ""
        var peIsVideoField = ""

        var smhType = ""
        var smhCreateVeiName = ""
        var smiType = ""
        var smiPathField = ""
        var smiVeiField = ""
        var smiIsVideoField = ""
        var smiSpoilerField = ""

        var veiType = ""
        var veiRoundField = ""
        var veiMutedField = ""
        var veiStartField = ""
        var veiEndField = ""
        var veiEstDurField = ""
        var veiResWField = ""
        var veiResHField = ""
        var veiBitrateField = ""
        var veiOrigPathField = ""

        // 48a. Discover VideoEditedInfo class structurally (has both TLRPC$InputFile and TLRPC$InputEncryptedFile fields)
        val tlInputFileType = findTlInputFileType()
        val tlInputEncFileType = findTlInputEncryptedFileType()
        classDefForEach { cls ->
            if (veiType.isNotEmpty()) return@classDefForEach
            val hasInput = cls.fields.any { it.type == tlInputFileType }
            val hasEnc = cls.fields.any { it.type == tlInputEncFileType }
            if (hasInput && hasEnc) {
                veiType = cls.type
            }
        }

        // Resolve VideoEditedInfo fields structurally from MediaController.convertVideo (unique caller of ConvertVideoParams.of)
        // Exact source-code read order in convertVideo:
        //   String[0] = originalPath
        //   long[0..3] = estimatedSize, startTime, avatarStartTime, endTime
        //   int[0..7]  = resultWidth, resultHeight, rotationValue, originalWidth, originalHeight, framerate, bitrate, originalBitrate
        if (veiType.isNotEmpty()) {
            classDefForEach { cls ->
                if (veiResWField.isNotEmpty()) return@classDefForEach
                for (m in cls.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    val callsCvpOf = insns.any { insn ->
                        val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        insn.opcode == Opcode.INVOKE_STATIC_RANGE &&
                            r != null &&
                            r.definingClass == "Lorg/telegram/messenger/video/MediaCodecVideoConvertor\$ConvertVideoParams;" &&
                            r.name == "of"
                    }
                    if (!callsCvpOf) continue
                    val strFields = mutableListOf<String>()
                    val longFields = mutableListOf<String>()
                    val intFields = mutableListOf<String>()
                    for (insn in insns) {
                        val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (fr.definingClass != veiType) continue
                        if (insn.opcode == Opcode.IGET_OBJECT && fr.type == "Ljava/lang/String;" && !strFields.contains(fr.name)) {
                            strFields.add(fr.name)
                        } else if (insn.opcode == Opcode.IGET_WIDE && fr.type == "J" && !longFields.contains(fr.name)) {
                            longFields.add(fr.name)
                        } else if (insn.opcode == Opcode.IGET && fr.type == "I" && !intFields.contains(fr.name)) {
                            intFields.add(fr.name)
                        }
                        if (strFields.size >= 1 && longFields.size >= 4 && intFields.size >= 8) break
                    }
                    if (strFields.size >= 1) veiOrigPathField = strFields[0]
                    if (longFields.size >= 4) {
                        veiStartField = longFields[1]
                        veiEndField = longFields[3]
                    }
                    if (intFields.size >= 7) {
                        veiResWField = intFields[0]
                        veiResHField = intFields[1]
                        veiBitrateField = intFields[6]
                    }
                    break
                }
            }
        }

        // Resolve veiEstDurField (estimatedDuration:J) where DocumentAttribute.round_message is populated
        if (veiType.isNotEmpty()) {
            classDefForEach { cls ->
                if (veiEstDurField.isNotEmpty()) return@classDefForEach
                for (m in cls.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    val hasRoundMsg = insns.any { insn ->
                        val r = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        insn.opcode == Opcode.IPUT_BOOLEAN &&
                            r != null &&
                            r.definingClass == "Lorg/telegram/tgnet/TLRPC\$DocumentAttribute;" &&
                            r.name == "round_message"
                    }
                    if (!hasRoundMsg) continue
                    for (i in insns.indices) {
                        val r = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (veiEstDurField.isEmpty() &&
                            insns[i].opcode == Opcode.IGET_WIDE &&
                            r.definingClass == veiType &&
                            r.type == "J" &&
                            r.name != veiStartField &&
                            r.name != veiEndField
                        ) {
                            var hasDiv1000 = false
                            for (j in (i + 1) until minOf(insns.size, i + 8)) {
                                if (insns[j] is WideLiteralInstruction && (insns[j] as WideLiteralInstruction).wideLiteral == 0x408f400000000000L) {
                                    hasDiv1000 = true
                                    break
                                }
                            }
                            if (hasDiv1000) {
                                veiEstDurField = r.name
                            }
                        }
                    }
                }
            }
        }

        // 48b. Discover PhotoViewer.sendPressed(ZIIZZZ)V & PhotoViewer Send OnLongClickListener
        if (pvClsDef != null) {
            pvSendPressedName = pvClsDef.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    m.parameters.size == 6 &&
                    m.parameters[0].type == "Z" &&
                    m.parameters[1].type == "I" &&
                    m.parameters[2].type == "I" &&
                    m.parameters[3].type == "Z" &&
                    m.parameters[4].type == "Z" &&
                    m.parameters[5].type == "Z" &&
                    m.returnType == "V"
            }?.name ?: ""
        }

        var pvSendLongClickType: String? = null
        var pvPopupInsertIdx = -1
        var pvPopupPvReg = -1
        var pvPopupOptReg = -1

        classDefForEach { cls ->
            if (pvSendLongClickType != null) return@classDefForEach
            if (!cls.interfaces.contains("Landroid/view/View\$OnLongClickListener;")) return@classDefForEach
            val onLong = cls.methods.firstOrNull { m ->
                m.name == "onLongClick" && m.parameters.size == 1 && m.parameters[0].type == "Landroid/view/View;" && m.returnType == "Z"
            } ?: return@classDefForEach
            val insns = onLong.implementation?.instructions?.toList() ?: return@classDefForEach
            val hasPv = insns.any { insn ->
                val r = (insn as? ReferenceInstruction)?.reference
                r is TypeReference && r.type == "Lorg/telegram/ui/PhotoViewer;"
            }
            if (!hasPv) return@classDefForEach
            for (i in insns.indices) {
                val lit = (insns[i] as? NarrowLiteralInstruction)?.narrowLiteral
                if (lit != 0x7f080561) continue
                for (j in (i + 1) until minOf(insns.size, i + 10)) {
                    val r = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (insns[j].opcode == Opcode.INVOKE_VIRTUAL &&
                        r.parameterTypes == listOf("I", "Ljava/lang/CharSequence;", "Ljava/lang/Runnable;", "Z") &&
                        r.returnType == "V"
                    ) {
                        val candidateIoType = r.definingClass
                        val candidateAddName = r.name
                        var countCallIdx = -1
                        var optReg = -1
                        for (k in (j + 1) until minOf(insns.size, j + 40)) {
                            val rk = (insns[k] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (insns[k].opcode == Opcode.INVOKE_VIRTUAL &&
                                rk.definingClass == candidateIoType &&
                                rk.parameterTypes.isEmpty() &&
                                rk.returnType == "I"
                            ) {
                                countCallIdx = k
                                optReg = (insns[k] as FiveRegisterInstruction).registerC
                                break
                            }
                        }
                        if (countCallIdx > 0 && optReg in 0..15) {
                            var foundIsVideo = ""
                            var foundPvReg = -1
                            for (k in (j - 1) downTo maxOf(0, j - 300)) {
                                val rk = (insns[k] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                                if (insns[k].opcode == Opcode.IGET_BOOLEAN &&
                                    rk.definingClass == "Lorg/telegram/ui/PhotoViewer;" &&
                                    rk.type == "Z"
                                ) {
                                    val candidateReg = (insns[k] as TwoRegisterInstruction).registerB
                                    if (candidateReg in 0..15) {
                                        foundIsVideo = rk.name
                                        foundPvReg = candidateReg
                                    }
                                }
                            }
                            if (foundIsVideo.isNotEmpty() && foundPvReg in 0..15) {
                                pvSendLongClickType = cls.type
                                ioType = candidateIoType
                                ioPvAddItemName = candidateAddName
                                pvIsVideoField = foundIsVideo
                                pvPopupInsertIdx = countCallIdx
                                pvPopupPvReg = foundPvReg
                                pvPopupOptReg = optReg
                                break
                            }
                        }
                    }
                }
                if (pvSendLongClickType != null) break
            }
        }

        var hookedPvPopup = false
        if (pvSendLongClickType != null && pvPopupInsertIdx >= 0 && pvPopupPvReg in 0..15 && pvPopupOptReg in 0..15) {
            mutableClassDefBy(pvSendLongClickType!!).methods.firstOrNull {
                it.name == "onLongClick" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/view/View;"
            }?.let { mOnLong ->
                mOnLong.addInstructions(
                    pvPopupInsertIdx,
                    "invoke-static {v$pvPopupPvReg, v$pvPopupOptReg}, $MEDIA_TOOLS_CLASS->onPhotoViewerSendPopup(Ljava/lang/Object;Ljava/lang/Object;)V",
                )
                hookedPvPopup = true
            }
        }

        // 48c. Discover Gallery Send OnLongClickListener (ChatAttachAlert + ItemOptions) & ChatAttachAlertPhotoLayout
        var galSendLongClickType: String? = null
        var galShowIdx = -1
        var galShowName = ""
        var galCaReg = -1
        var galOptReg = -1

        if (ioType.isNotEmpty()) {
            classDefForEach { cls ->
                if (galSendLongClickType != null || cls.type == pvSendLongClickType) return@classDefForEach
                if (!cls.interfaces.contains("Landroid/view/View\$OnLongClickListener;")) return@classDefForEach
                val onLong = cls.methods.firstOrNull { m ->
                    m.name == "onLongClick" && m.parameters.size == 1 && m.parameters[0].type == "Landroid/view/View;" && m.returnType == "Z"
                } ?: return@classDefForEach
                val insns = onLong.implementation?.instructions?.toList() ?: return@classDefForEach

                // Must read ChatAttachAlertPhotoLayout field from ChatAttachAlert instance
                var foundCaType = ""
                var foundPlField = ""
                var foundCaReg = -1
                for (insn in insns) {
                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (insn.opcode == Opcode.IGET_OBJECT &&
                        fr.type == "Lorg/telegram/ui/Components/ChatAttachAlertPhotoLayout;"
                    ) {
                        val reg = (insn as TwoRegisterInstruction).registerB
                        if (reg in 0..15) {
                            foundCaType = fr.definingClass
                            foundPlField = fr.name
                            foundCaReg = reg
                            break
                        }
                    }
                }
                if (foundCaType.isEmpty()) return@classDefForEach

                // Find 0x7f080561 (msg_calendar2) -> ioType.add(I, CharSequence, Runnable, Z)V
                var foundAddName = ""
                var lastAddIdx = -1
                for (i in insns.indices) {
                    val lit = (insns[i] as? NarrowLiteralInstruction)?.narrowLiteral
                    if (lit == 0x7f080561) {
                        for (j in (i + 1) until minOf(insns.size, i + 10)) {
                            val r = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (insns[j].opcode == Opcode.INVOKE_VIRTUAL &&
                                r.definingClass == ioType &&
                                r.parameterTypes == listOf("I", "Ljava/lang/CharSequence;", "Ljava/lang/Runnable;", "Z") &&
                                r.returnType == "V"
                            ) {
                                foundAddName = r.name
                                break
                            }
                        }
                    }
                    if (foundAddName.isNotEmpty()) {
                        val r = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        if (insns[i].opcode == Opcode.INVOKE_VIRTUAL &&
                            r != null &&
                            r.definingClass == ioType &&
                            r.name == foundAddName &&
                            r.parameterTypes == listOf("I", "Ljava/lang/CharSequence;", "Ljava/lang/Runnable;", "Z")
                        ) {
                            lastAddIdx = i
                        }
                    }
                }
                if (foundAddName.isEmpty() || lastAddIdx < 0) return@classDefForEach

                // Find first ()V call on ioType after lastAddIdx (ItemOptions.show())
                for (k in (lastAddIdx + 1) until minOf(insns.size, lastAddIdx + 80)) {
                    val rk = (insns[k] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (insns[k].opcode == Opcode.INVOKE_VIRTUAL &&
                        rk.definingClass == ioType &&
                        rk.parameterTypes.isEmpty() &&
                        rk.returnType == "V"
                    ) {
                        val optReg = (insns[k] as FiveRegisterInstruction).registerC
                        if (optReg in 0..15) {
                            galSendLongClickType = cls.type
                            caType = foundCaType
                            caPhotoLayoutField = foundPlField
                            ioGalAddItemName = foundAddName
                            galShowIdx = k
                            galShowName = rk.name
                            galCaReg = foundCaReg
                            galOptReg = optReg
                            // Resolve ChatAttachAlert.sendPopupWindow (MessageSendPreview Dialog) right after ItemOptions.show()
                            for (pIdx in (k + 1) until minOf(insns.size - 1, k + 10)) {
                                if (insns[pIdx].opcode == Opcode.IGET_OBJECT) {
                                    val pf = (insns[pIdx] as? ReferenceInstruction)?.reference as? FieldReference
                                    val nextM = (insns[pIdx + 1] as? ReferenceInstruction)?.reference as? MethodReference
                                    if (pf != null && pf.definingClass == foundCaType &&
                                        insns[pIdx + 1].opcode == Opcode.INVOKE_VIRTUAL &&
                                        nextM != null && nextM.parameterTypes == listOf(ioType)
                                    ) {
                                        caSendPopupField = pf.name
                                        break
                                    }
                                }
                            }
                            break
                        }
                    }
                }
            }
        }

        var hookedGalPopup = false
        if (galSendLongClickType != null && galShowIdx >= 0 && galShowName.isNotEmpty() && galCaReg in 0..15 && galOptReg in 0..15) {
            mutableClassDefBy(galSendLongClickType!!).methods.firstOrNull {
                it.name == "onLongClick" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/view/View;"
            }?.let { mOnLong ->
                mOnLong.addInstructions(
                    galShowIdx + 1,
                    "invoke-virtual {v$galOptReg}, $ioType->$galShowName()V",
                )
                mOnLong.replaceInstruction(
                    galShowIdx,
                    "invoke-static {v$galCaReg, v$galOptReg}, $MEDIA_TOOLS_CLASS->onGallerySendPopup(Ljava/lang/Object;Ljava/lang/Object;)V",
                )
                hookedGalPopup = true
            }
        }

        // ItemOptions.dismiss()V (unique ()V calling a method named "dismiss")
        if (ioType.isNotEmpty()) {
            val ioDef = classDefByOrNull(ioType)
            if (ioDef != null) {
                ioDismissName = ioDef.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.isEmpty() &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            insn.opcode == Opcode.INVOKE_VIRTUAL && r != null && r.name == "dismiss"
                        } == true
                }?.name ?: ""
            }
        }

        // ChatAttachAlert.sendPressed()V (unique ()V calling performHapticFeedback)
        if (caType.isNotEmpty()) {
            val caDef = classDefByOrNull(caType)
            if (caDef != null) {
                caSendPressedName = caDef.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.isEmpty() &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            r != null && r.definingClass == "Landroid/view/View;" && r.name == "performHapticFeedback"
                        } == true
                }?.name ?: ""
            }
        }

        // ChatAttachAlertPhotoLayout fields & methods (selectedPhotos, uncompItem, spoilerItem, onMenuItemClick, updateMenu)
        var hookedGalMenu = false
        val plDef = classDefByOrNull("Lorg/telegram/ui/Components/ChatAttachAlertPhotoLayout;")
        if (plDef != null) {
            plSelectedPhotosField = plDef.fields.firstOrNull { f ->
                (f.accessFlags and AccessFlags.STATIC.value) != 0 && f.type == "Ljava/util/HashMap;"
            }?.name ?: ""

            for (m in plDef.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                for (i in insns.indices) {
                    val lit = (insns[i] as? NarrowLiteralInstruction)?.narrowLiteral ?: continue
                    if (lit == 0x7f080598 && plUncompItemField.isEmpty()) {
                        for (j in (i + 1) until minOf(insns.size, i + 12)) {
                            val fr = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (insns[j].opcode == Opcode.IPUT_OBJECT && fr.definingClass == plDef.type) {
                                plUncompItemField = fr.name
                                break
                            }
                        }
                    } else if (lit == 0x7f08068c && plSpoilerItemField.isEmpty()) {
                        for (j in (i + 1) until minOf(insns.size, i + 12)) {
                            val fr = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (insns[j].opcode == Opcode.IPUT_OBJECT && fr.definingClass == plDef.type) {
                                plSpoilerItemField = fr.name
                                break
                            }
                        }
                    }
                }
            }

            var plUpdateMenuName = ""
            for (m in plDef.methods) {
                if ((m.accessFlags and AccessFlags.STATIC.value) != 0 ||
                    m.parameters.size != 1 ||
                    m.parameters[0].type != "I" ||
                    m.returnType != "V"
                ) continue
                val insns = m.implementation?.instructions?.toList() ?: continue
                var refsSel = false
                var refsUncomp = false
                var refsSpoiler = false
                for (insn in insns) {
                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (fr.definingClass != plDef.type) continue
                    if (plSelectedPhotosField.isNotEmpty() && fr.name == plSelectedPhotosField) refsSel = true
                    if (plUncompItemField.isNotEmpty() && fr.name == plUncompItemField) refsUncomp = true
                    if (plSpoilerItemField.isNotEmpty() && fr.name == plSpoilerItemField) refsSpoiler = true
                }
                if (refsSel && plMenuClickName.isEmpty()) {
                    plMenuClickName = m.name
                }
                if (refsUncomp && refsSpoiler && plUpdateMenuName.isEmpty()) {
                    plUpdateMenuName = m.name
                }
            }

            if (plUpdateMenuName.isNotEmpty()) {
                val mPl = mutableClassDefBy(plDef)
                mPl.methods.firstOrNull {
                    it.name == plUpdateMenuName && it.parameters.size == 1 && it.parameters[0].type == "I" && it.returnType == "V"
                }?.let { mUpd ->
                    val insns = mUpd.implementation?.instructions?.toList().orEmpty()
                    val rets = insns.indices.filter { insns[it].opcode == Opcode.RETURN_VOID }
                    for (idx in rets.reversed()) {
                        mUpd.addInstructions(
                            idx + 1,
                            "return-void",
                        )
                        mUpd.replaceInstruction(
                            idx,
                            "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onGalleryMenuUpdated(Ljava/lang/Object;)V",
                        )
                    }
                    if (rets.isNotEmpty()) hookedGalMenu = true
                }
            }
        }

        // PhotoEntry.isVideo:Z (MediaController$PhotoEntry extends MediaEditState; ctor (IIIIIIJJLjava/lang/String;Z)V sets superclass boolean)
        classDefForEach { cls ->
            if (peIsVideoField.isNotEmpty()) return@classDefForEach
            val ctor = cls.methods.firstOrNull { m ->
                m.name == "<init>" &&
                    m.parameters.size == 10 &&
                    m.parameters[8].type == "Ljava/lang/String;" &&
                    m.parameters[9].type == "Z"
            } ?: return@classDefForEach
            val insns = ctor.implementation?.instructions?.toList() ?: return@classDefForEach
            for (insn in insns) {
                val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                if (insn.opcode == Opcode.IPUT_BOOLEAN && fr.definingClass == cls.superclass && fr.type == "Z") {
                    peIsVideoField = fr.name

                    break
                }
            }
        }

        // VideoEditedInfo.roundVideo:Z & mutedVideo:Z via non-obfuscated ConvertVideoParams.isRound / muted
        if (veiType.isNotEmpty()) {
            val cvpDef = classDefByOrNull("Lorg/telegram/messenger/video/MediaCodecVideoConvertor\$ConvertVideoParams;")
            if (cvpDef != null) {
                for (m in cvpDef.methods) {
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    for (i in insns.indices) {
                        val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (insns[i].opcode == Opcode.IPUT_BOOLEAN && fr.definingClass == cvpDef.type) {
                            if (fr.name == "isRound" && veiRoundField.isEmpty()) {
                                for (j in (i - 1) downTo maxOf(0, i - 4)) {
                                    val gfr = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                                    if (insns[j].opcode == Opcode.IGET_BOOLEAN && gfr.definingClass == veiType && gfr.type == "Z") {
                                        veiRoundField = gfr.name
                                        break
                                    }
                                }
                            } else if (fr.name == "muted" && veiMutedField.isEmpty()) {
                                for (j in (i - 1) downTo maxOf(0, i - 4)) {
                                    val gfr = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                                    if (insns[j].opcode == Opcode.IGET_BOOLEAN && gfr.definingClass == veiType && gfr.type == "Z") {
                                        veiMutedField = gfr.name
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 48d. Discover SendMessagesHelper.prepareSendingMedia(ArrayList, ...) & SendingMediaInfo fields
        var smhPrepareName = ""
        var hookedPrepareMedia = false
        if (veiType.isNotEmpty()) {
            classDefForEach { cls ->
                if (smhType.isNotEmpty()) return@classDefForEach
                val createVeiM = cls.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                        m.parameters.size == 2 &&
                        m.parameters[0].type == "J" &&
                        m.parameters[1].type == "Ljava/lang/String;" &&
                        m.returnType == veiType
                } ?: return@classDefForEach

                val prepM = cls.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                        m.parameters.size >= 10 &&
                        m.parameters[0].type == "Ljava/util/ArrayList;" &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            r != null && r.definingClass == cls.type && r.name == createVeiM.name && r.returnType == veiType
                        } == true
                } ?: return@classDefForEach

                smhType = cls.type
                smhCreateVeiName = createVeiM.name
                smhPrepareName = prepM.name

                val pInsns = prepM.implementation?.instructions?.toList().orEmpty()
                // Find SendingMediaInfo class, path field, vei field right before createVei call
                for (i in pInsns.indices) {
                    val r = (pInsns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (pInsns[i].opcode == Opcode.INVOKE_STATIC &&
                        r.definingClass == cls.type &&
                        r.name == createVeiM.name &&
                        r.returnType == veiType
                    ) {
                        for (j in (i - 1) downTo maxOf(0, i - 10)) {
                            val fr = (pInsns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (pInsns[j].opcode == Opcode.IGET_OBJECT && fr.type == "Ljava/lang/String;" && smiPathField.isEmpty()) {
                                smiType = fr.definingClass
                                smiPathField = fr.name
                            }
                            if (pInsns[j].opcode == Opcode.IGET_OBJECT && fr.type == veiType && smiVeiField.isEmpty()) {
                                if (smiType.isEmpty()) smiType = fr.definingClass
                                smiVeiField = fr.name
                            }
                        }
                        if (smiType.isNotEmpty() && smiPathField.isNotEmpty()) break
                    }
                }

                // Fallback for smiVeiField from smiType fields
                if (smiType.isNotEmpty() && smiVeiField.isEmpty()) {
                    smiVeiField = classDefByOrNull(smiType)?.fields?.firstOrNull { it.type == veiType }?.name ?: ""
                }

                // Find smiIsVideoField (SendingMediaInfo.isVideo:Z): first IGET_BOOLEAN on smiType right after
                // VideoEditedInfo.needConvert()Z following TL_documentAttributeVideo creation (avoids isLivePhoto:Z!)
                if (smiType.isNotEmpty()) {
                    for (i in pInsns.indices) {
                        val tr = (pInsns[i] as? ReferenceInstruction)?.reference as? TypeReference ?: continue
                        if (pInsns[i].opcode == Opcode.NEW_INSTANCE &&
                            tr.type == "Lorg/telegram/tgnet/TLRPC\$TL_documentAttributeVideo;"
                        ) {
                            for (j in (i + 1) until minOf(pInsns.size, i + 25)) {
                                val mr = (pInsns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                                if (pInsns[j].opcode == Opcode.INVOKE_VIRTUAL &&
                                    mr.definingClass == veiType &&
                                    mr.parameterTypes.isEmpty() &&
                                    mr.returnType == "Z"
                                ) {
                                    for (k in (j + 1) until minOf(pInsns.size, j + 8)) {
                                        val fr2 = (pInsns[k] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                                        if (pInsns[k].opcode == Opcode.IGET_BOOLEAN && fr2.definingClass == smiType && fr2.type == "Z") {
                                            smiIsVideoField = fr2.name
                                            break
                                        }
                                    }
                                    if (smiIsVideoField.isNotEmpty()) break
                                }
                            }
                            if (smiIsVideoField.isNotEmpty()) break
                        }
                    }
                }

                // Find smiSpoilerField: boolean field of smiType read as the sole smi boolean inside Runnable workers instantiated by prepM
                if (smiType.isNotEmpty()) {
                    val instantiated = pInsns.mapNotNull { insn ->
                        if (insn.opcode == Opcode.NEW_INSTANCE) {
                            ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type
                        } else null
                    }.distinct()
                    for (workerType in instantiated) {
                        val wDef = classDefByOrNull(workerType) ?: continue
                        if (!wDef.interfaces.contains("Ljava/lang/Runnable;")) continue
                        val boolFields = mutableSetOf<String>()
                        for (wm in wDef.methods) {
                            val wInsns = wm.implementation?.instructions ?: continue
                            for (wi in wInsns) {
                                val fr = (wi as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                                if (wi.opcode == Opcode.IGET_BOOLEAN && fr.definingClass == smiType && fr.type == "Z") {
                                    boolFields.add(fr.name)
                                }
                            }
                        }
                        if (boolFields.size == 1 && boolFields.first() != smiIsVideoField) {
                            smiSpoilerField = boolFields.first()
                            break
                        }
                    }
                }
            }
        }

        var hookedRoundAttr = false
        var hookedRoundCacheBypass = false
        if (smhType.isNotEmpty() && smhPrepareName.isNotEmpty()) {
            mutableClassDefBy(smhType).methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) != 0 &&
                    m.name == smhPrepareName &&
                    m.parameters.isNotEmpty() &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.returnType == "V"
            }?.let { mPrep ->
                // Locate both hook sites on original prepInsns, then inject strictly bottom-up
                val prepInsns = mPrep.implementation?.instructions?.toList().orEmpty()
                var roundAttrAddIdx = -1
                var roundAttrReg = -1
                var roundAttrVeiReg = -1
                for (i in prepInsns.indices) {
                    val tr = (prepInsns[i] as? ReferenceInstruction)?.reference as? TypeReference ?: continue
                    if (prepInsns[i].opcode == Opcode.NEW_INSTANCE &&
                        tr.type == "Lorg/telegram/tgnet/TLRPC\$TL_documentAttributeVideo;"
                    ) {
                        var addIdx = -1
                        var attrReg = -1
                        var veiReg = -1
                        for (j in (i + 1) until minOf(prepInsns.size, i + 16)) {
                            val mr = (prepInsns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (prepInsns[j].opcode == Opcode.INVOKE_VIRTUAL &&
                                mr.definingClass == "Ljava/util/ArrayList;" &&
                                mr.name == "add" &&
                                mr.parameterTypes == listOf("Ljava/lang/Object;")
                            ) {
                                addIdx = j
                                attrReg = (prepInsns[j] as? FiveRegisterInstruction)?.registerD ?: -1
                                break
                            }
                        }
                        if (addIdx >= 0 && attrReg in 0..15) {
                            for (k in (addIdx + 1) until minOf(prepInsns.size, addIdx + 5)) {
                                if (prepInsns[k].opcode == Opcode.IF_EQZ) {
                                    val candidateReg = (prepInsns[k] as? OneRegisterInstruction)?.registerA ?: -1
                                    val nextMr = (prepInsns.getOrNull(k + 1) as? ReferenceInstruction)?.reference as? MethodReference
                                    if (candidateReg in 0..15 &&
                                        nextMr != null &&
                                        nextMr.definingClass == veiType &&
                                        nextMr.parameterTypes.isEmpty() &&
                                        nextMr.returnType == "Z"
                                    ) {
                                        veiReg = candidateReg
                                        break
                                    }
                                }
                            }
                        }
                        if (addIdx >= 0 && attrReg in 0..15 && veiReg in 0..15) {
                            roundAttrAddIdx = addIdx
                            roundAttrReg = attrReg
                            roundAttrVeiReg = veiReg
                            break
                        }
                    }
                }

                // Locate MessagesStorage.getSentFileContent(int, String): Object[] right before video creation
                var cacheMoveIdx = -1
                var cacheResReg = -1
                var cacheVeiReg = -1
                if (roundAttrAddIdx > 0 && veiType.isNotEmpty()) {
                    for (i in (roundAttrAddIdx - 1) downTo maxOf(0, roundAttrAddIdx - 600)) {
                        val mr = (prepInsns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (prepInsns[i].opcode == Opcode.INVOKE_VIRTUAL &&
                            mr.parameterTypes == listOf("I", "Ljava/lang/String;") &&
                            mr.returnType == "[Ljava/lang/Object;" &&
                            i + 1 < prepInsns.size &&
                            prepInsns[i + 1].opcode == Opcode.MOVE_RESULT_OBJECT
                        ) {
                            val resReg = (prepInsns[i + 1] as? OneRegisterInstruction)?.registerA ?: -1
                            var foundVeiReg = -1
                            for (b in (i - 1) downTo maxOf(0, i - 35)) {
                                if (prepInsns[b].opcode == Opcode.IGET_OBJECT) {
                                    val fr = (prepInsns[b] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fr != null && fr.definingClass == veiType) {
                                        foundVeiReg = (prepInsns[b] as? TwoRegisterInstruction)?.registerB ?: -1
                                        break
                                    }
                                }
                            }
                            if (resReg in 0..15 && foundVeiReg in 0..15) {
                                cacheMoveIdx = i + 1
                                cacheResReg = resReg
                                cacheVeiReg = foundVeiReg
                                break
                            }
                        }
                    }
                }

                // Strictly bottom-up: (1) roundAttrAddIdx + 1, (2) cacheMoveIdx + 1, (3) index 0
                if (roundAttrAddIdx >= 0) {
                    mPrep.addInstructions(
                        roundAttrAddIdx + 1,
                        "invoke-static {v$roundAttrReg, v$roundAttrVeiReg}, $MEDIA_TOOLS_CLASS->applyRoundVideoAttribute(Ljava/lang/Object;Ljava/lang/Object;)V",
                    )
                    hookedRoundAttr = true
                }
                if (cacheMoveIdx >= 0 && (roundAttrAddIdx < 0 || cacheMoveIdx < roundAttrAddIdx)) {
                    mPrep.addInstructions(
                        cacheMoveIdx + 1,
                        """
                        invoke-static {v$cacheResReg, v$cacheVeiReg}, $MEDIA_TOOLS_CLASS->filterSentFileCacheForRound([Ljava/lang/Object;Ljava/lang/Object;)[Ljava/lang/Object;
                        move-result-object v$cacheResReg
                        """.trimIndent(),
                    )
                    hookedRoundCacheBypass = true
                }
                mPrep.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onPrepareSendingMedia(Ljava/util/ArrayList;)V",
                )
                hookedPrepareMedia = true
            }
        }

        val sendMenuStatus = if (hookedPvPopup && hookedGalPopup && hookedGalMenu && hookedPrepareMedia && hookedRoundAttr && hookedRoundCacheBypass && caSendPopupField.isNotEmpty() && veiRoundField.isNotEmpty() && veiResWField.isNotEmpty() && smiSpoilerField.isNotEmpty()) {
            "ok"
        } else {
            "part($hookedPvPopup/$hookedGalPopup/$hookedGalMenu/$hookedPrepareMedia/$hookedRoundAttr/$hookedRoundCacheBypass/${caSendPopupField.isNotEmpty()}/${veiRoundField.isNotEmpty()}/${veiResWField.isNotEmpty()}/${smiSpoilerField.isNotEmpty()})"
        }

        // 49. Media Stage 2: Clear Chat Cache in DialogsActivity multi-select (actionId == 103)
        // (ChatActivity 3-dots header menu is handled directly in VortexGramMessageMenu.onCreateChatHeaderMenu)
        var chatCacheStatus = "miss"
        var dialogsActType = ""
        var dialogsActMethodName = ""
        var dlgClearCacheField = ""
        var dlgClearCacheFieldType = ""
        var dlgUpdateMenuMethodName = ""
        classDefForEach { cls ->
            if (dialogsActType.isNotEmpty()) return@classDefForEach
            val targetM = cls.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    m.parameters.size == 5 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type == "I" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "Z" &&
                    m.parameters[4].type == "Ljava/util/HashSet;" &&
                    m.returnType == "V"
            } ?: return@classDefForEach
            var foundField = ""
            var foundFieldType = ""
            for (m in cls.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                for (i in insns.indices) {
                    if ((insns[i] as? NarrowLiteralInstruction)?.narrowLiteral == 0x7f080570) {
                        for (j in (i + 1) until minOf(insns.size, i + 10)) {
                            val fr = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (insns[j].opcode == Opcode.IPUT_OBJECT && fr.definingClass == cls.type) {
                                foundField = fr.name
                                foundFieldType = fr.type
                                break
                            }
                        }
                        if (foundField.isNotEmpty()) break
                    }
                }
                if (foundField.isNotEmpty()) break
            }
            if (foundField.isNotEmpty()) {
                dialogsActType = cls.type
                dialogsActMethodName = targetM.name
                dlgClearCacheField = foundField
                dlgClearCacheFieldType = foundFieldType
                dlgUpdateMenuMethodName = cls.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "Z" &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            insn.opcode == Opcode.IGET_OBJECT && fr != null && fr.definingClass == cls.type && fr.name == foundField
                        } == true
                }?.name ?: ""
            }
        }
        if (dialogsActType.isNotEmpty() && dialogsActMethodName.isNotEmpty()) {
            val mDlg = mutableClassDefBy(dialogsActType)
            var hookedAct = false
            var hookedUpd = false
            mDlg.methods.firstOrNull { m ->
                m.name == dialogsActMethodName &&
                    m.parameters.size == 5 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type == "I" &&
                    m.returnType == "V"
            }?.let { mAct ->
                mAct.addInstructions(
                    0,
                    """
                    move-object/from16 v0, p0
                    move-object/from16 v1, p1
                    move/from16 v2, p2
                    invoke-static {v0, v1, v2}, $MEDIA_TOOLS_CLASS->onDialogsSelectedAction(Ljava/lang/Object;Ljava/util/ArrayList;I)Z
                    move-result v0
                    if-eqz v0, :vg_dlg_cache_orig
                    return-void
                    :vg_dlg_cache_orig
                    nop
                    """.trimIndent(),
                )
                hookedAct = true
            }
            if (dlgUpdateMenuMethodName.isNotEmpty() && dlgClearCacheField.isNotEmpty() && dlgClearCacheFieldType.isNotEmpty()) {
                mDlg.methods.firstOrNull { m ->
                    m.name == dlgUpdateMenuMethodName &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "Z" &&
                        m.returnType == "V"
                }?.let { mUpd ->
                    val insns = mUpd.implementation?.instructions?.toList().orEmpty()
                    val rets = insns.indices.filter { insns[it].opcode == Opcode.RETURN_VOID }
                    for (idx in rets.reversed()) {
                        mUpd.addInstructions(
                            idx + 1,
                            """
                            iget-object v0, v0, $dialogsActType->$dlgClearCacheField:$dlgClearCacheFieldType
                            invoke-static {v0}, $MEDIA_TOOLS_CLASS->onDialogsUpdateClearCacheItem(Ljava/lang/Object;)V
                            return-void
                            """.trimIndent(),
                        )
                        mUpd.replaceInstruction(idx, "move-object/from16 v0, p0")
                    }
                    if (rets.isNotEmpty()) hookedUpd = true
                }
            }
            chatCacheStatus = if (hookedAct && hookedUpd) "ok" else "part($hookedAct/$hookedUpd)"
        }

        val flJavaClass = (fileLoadOpType ?: "").removePrefix("L").removeSuffix(";").replace('/', '.')
        val ioJavaClass = ioType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val caJavaClass = caType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val smhJavaClass = smhType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val veiJavaClass = veiType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val stage2Status = "dlDiag=$dlDiagStatus,sendMenu=$sendMenuStatus,chatCache=$chatCacheStatus"
        val packedStage2Bridge = listOf(
            stage2Status,
            flJavaClass,
            flDcIdField,
            flTotalBytesField,
            flChunkSizeField,
            flMaxReqField,
            pvIsVideoField,
            pvSendPressedName,
            ioJavaClass,
            ioPvAddItemName,
            ioGalAddItemName,
            caJavaClass,
            caPhotoLayoutField,
            caSendPressedName,
            plSelectedPhotosField,
            plMenuClickName,
            plUncompItemField,
            plSpoilerItemField,
            peIsVideoField,
            smhJavaClass,
            smhCreateVeiName,
            smiPathField,
            smiVeiField,
            smiIsVideoField,
            smiSpoilerField,
            veiJavaClass,
            veiRoundField,
            veiStartField,
            veiEndField,
            veiEstDurField,
            veiResWField,
            veiResHField,
            veiBitrateField,
            veiOrigPathField,
            veiMutedField,
            ioDismissName,
            caSendPopupField,
        ).joinToString("|")

        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            """
            const-string v0, "$packedStage2Bridge"
            invoke-static {v0}, $MEDIA_TOOLS_CLASS->registerStage2Bridge(Ljava/lang/String;)V
            """.trimIndent(),
        )

        // 50. Media Stage 3.1: Stop video prefetch on pause, compact Video Speed & Buffer HUD, configurable double-tap seek step
        var vpGetBufPosName = ""
        var vpGetCurPosName = ""
        var vpGetDurName = ""
        var loadControlType = ""
        var hookedLcReg = false
        var hookedVpLifecycle = false
        var hookedLcBlock = false
        var hookedStreamOp = false
        var hookedFlReq = false
        var flStartDlReqName = ""
        var flPauseName = ""
        var flPausedField = ""
        var flClearOpName = ""
        var flAccountField = ""
        var flFileNameField = ""
        var fileLoaderClassName = ""
        var fileLoaderGetInstName = ""
        var fileLoaderCancelName = ""
        var utilStageQueueField = ""
        var dispatchQueuePostName = ""
        var pvWindowViewFieldInPv = ""
        var hookedDtMain = false
        var hookedDtTail = false

        // 50a. VideoPlayer (obc) getters, lifecycle hooks, and DefaultLoadControl registration
        if (vpType.isNotEmpty()) {
            val vpDef = classDefByOrNull(vpType)
            if (vpDef != null) {
                val setVolDef = vpDef.methods.firstOrNull { m ->
                    m.name == vpSetVolumeName && m.parameters.size == 1 && m.parameters[0].type == "F" && m.returnType == "V"
                }
                val exoFieldType = setVolDef?.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    val r = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (insn.opcode == Opcode.IGET_OBJECT && r != null && r.definingClass == vpType) r.type else null
                } ?: ""
                val exoFieldName = setVolDef?.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    val r = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (insn.opcode == Opcode.IGET_OBJECT && r != null && r.definingClass == vpType) r.name else null
                } ?: ""

                var vpPauseName = ""
                var vpPlayName = ""
                var vpPlayWhenReadyField = ""
                var vpSetPlayWhenReadyName = ""
                var vpSeekToName = ""
                var vpReleaseName = ""

                for (m in vpDef.methods) {
                    if ((m.accessFlags and AccessFlags.STATIC.value) != 0) continue
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    if (m.parameters.isEmpty() && m.returnType == "J") {
                        val hasUnset = insns.any { (it as? WideLiteralInstruction)?.wideLiteral == Long.MIN_VALUE + 1L }
                        val callsGetDur = insns.any { insn ->
                            val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            r != null && r.name == "getDuration" && r.returnType == "J"
                        }
                        when {
                            !hasUnset && callsGetDur && vpGetBufPosName.isEmpty() -> vpGetBufPosName = m.name
                            hasUnset && !callsGetDur && vpGetCurPosName.isEmpty() -> vpGetCurPosName = m.name
                            hasUnset && callsGetDur && vpGetDurName.isEmpty() -> vpGetDurName = m.name
                        }
                    } else if (m.parameters.size == 2 && m.parameters[0].type == "J" && m.parameters[1].type == "Z" && m.returnType == "V") {
                        if (vpSeekToName.isEmpty()) vpSeekToName = m.name
                    } else if (m.parameters.isEmpty() && m.returnType == "V" && exoFieldType.isNotEmpty()) {
                        val isEnsure = insns.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == 0x8980000 }
                        if (!isEnsure) {
                            val callsExoBool = insns.any { insn ->
                                val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                r != null && r.definingClass == exoFieldType && r.parameterTypes == listOf("Z") && r.returnType == "V"
                            }
                            if (callsExoBool) {
                                // Distinguish pause (sets bool field = 0) vs play (sets bool field = 1)
                                for (i in 0 until minOf(insns.size - 1, 6)) {
                                    val lit = (insns[i] as? NarrowLiteralInstruction)?.narrowLiteral
                                    val nextInsn = insns[i + 1]
                                    val fr = (nextInsn as? ReferenceInstruction)?.reference as? FieldReference
                                    if (nextInsn.opcode == Opcode.IPUT_BOOLEAN && fr != null && fr.definingClass == vpType && fr.type == "Z") {
                                        if (lit == 0 && vpPauseName.isEmpty()) {
                                            vpPauseName = m.name
                                            if (vpPlayWhenReadyField.isEmpty()) vpPlayWhenReadyField = fr.name
                                        } else if (lit == 1 && vpPlayName.isEmpty()) {
                                            vpPlayName = m.name
                                            if (vpPlayWhenReadyField.isEmpty()) vpPlayWhenReadyField = fr.name
                                        }
                                        break
                                    }
                                }
                            }
                            if (vpReleaseName.isEmpty() && exoFieldName.isNotEmpty()) {
                                val nullsExo = insns.any { insn ->
                                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                                    insn.opcode == Opcode.IPUT_OBJECT && fr != null && fr.definingClass == vpType && fr.name == exoFieldName
                                }
                                val removesHashSet = insns.any { insn ->
                                    val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                    r != null && r.definingClass == "Ljava/util/HashSet;" && r.name == "remove"
                                }
                                if (nullsExo && removesHashSet) vpReleaseName = m.name
                            }
                        }
                    }
                }

                if (vpPlayWhenReadyField.isNotEmpty()) {
                    vpSetPlayWhenReadyName = vpDef.methods.firstOrNull { m ->
                        (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                            m.parameters.size == 1 &&
                            m.parameters[0].type == "Z" &&
                            m.returnType == "V" &&
                            m.implementation?.instructions?.take(4)?.any { insn ->
                                val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                                insn.opcode == Opcode.IPUT_BOOLEAN && fr != null && fr.definingClass == vpType && fr.name == vpPlayWhenReadyField
                            } == true
                    }?.name ?: ""
                }

                val mVp = mutableClassDefBy(vpDef)

                // Find DefaultLoadControl creation inside ensurePlayerCreated()V (0x8980000)
                mVp.methods.firstOrNull { m ->
                    m.parameters.isEmpty() && m.returnType == "V" &&
                        m.implementation?.instructions?.any { (it as? NarrowLiteralInstruction)?.narrowLiteral == 0x8980000 } == true
                }?.let { mEnsure ->
                    val eInsns = mEnsure.implementation?.instructions?.toList().orEmpty()
                    val regCount = mEnsure.implementation?.registerCount ?: 0
                    val backBufIdx = eInsns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is StringReference && ref.string == "backBufferDurationMs"
                    }
                    if (backBufIdx >= 0 && regCount in 1..16) {
                        for (k in (backBufIdx + 1) until minOf(eInsns.size, backBufIdx + 40)) {
                            val mr = (eInsns[k] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (eInsns[k].opcode == Opcode.INVOKE_DIRECT_RANGE &&
                                mr.name == "<init>" &&
                                mr.parameterTypes.size >= 8
                            ) {
                                val startReg = (eInsns[k] as? RegisterRangeInstruction)?.startRegister ?: -1
                                if (startReg in 0..15) {
                                    loadControlType = mr.definingClass
                                    mEnsure.addInstructions(
                                        k + 1,
                                        "invoke-static {p0, v$startReg}, $MEDIA_TOOLS_CLASS->registerVideoLoadControl(Ljava/lang/Object;Ljava/lang/Object;)V",
                                    )
                                    hookedLcReg = true
                                    break
                                }
                            }
                        }
                    }
                }

                var hookedPause = false
                var hookedPlay = false
                var hookedPwr = false
                var hookedSeek = false
                var hookedRelease = false
                if (vpPauseName.isNotEmpty()) {
                    mVp.methods.firstOrNull { it.name == vpPauseName && it.parameters.isEmpty() && it.returnType == "V" }?.let {
                        it.addInstructions(0, "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onVideoPlayerPaused(Ljava/lang/Object;)V")
                        hookedPause = true
                    }
                }
                if (vpPlayName.isNotEmpty()) {
                    mVp.methods.firstOrNull { it.name == vpPlayName && it.parameters.isEmpty() && it.returnType == "V" }?.let {
                        it.addInstructions(0, "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onVideoPlayerPlaying(Ljava/lang/Object;)V")
                        hookedPlay = true
                    }
                }
                if (vpSetPlayWhenReadyName.isNotEmpty()) {
                    mVp.methods.firstOrNull {
                        it.name == vpSetPlayWhenReadyName && it.parameters.size == 1 && it.parameters[0].type == "Z" && it.returnType == "V"
                    }?.let { mPwr ->
                        if ((mPwr.implementation?.registerCount ?: 0) <= 16) {
                            mPwr.addInstructions(0, "invoke-static {p0, p1}, $MEDIA_TOOLS_CLASS->onVideoPlayerPlayWhenReady(Ljava/lang/Object;Z)V")
                            hookedPwr = true
                        }
                    }
                }
                if (vpSeekToName.isNotEmpty()) {
                    mVp.methods.firstOrNull {
                        it.name == vpSeekToName && it.parameters.size == 2 && it.parameters[0].type == "J" && it.parameters[1].type == "Z" && it.returnType == "V"
                    }?.let {
                        it.addInstructions(0, "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onVideoPlayerSeek(Ljava/lang/Object;)V")
                        hookedSeek = true
                    }
                }
                if (vpReleaseName.isNotEmpty()) {
                    mVp.methods.firstOrNull { it.name == vpReleaseName && it.parameters.isEmpty() && it.returnType == "V" }?.let {
                        it.addInstructions(0, "invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->onVideoPlayerReleased(Ljava/lang/Object;)V")
                        hookedRelease = true
                    }
                }
                hookedVpLifecycle = hookedPause && hookedPlay && hookedPwr && hookedSeek && hookedRelease
            }
        }

        // 50b. DefaultLoadControl.shouldContinueLoading(LoadControl$Parameters)Z
        if (loadControlType.isNotEmpty()) {
            val lcDef = classDefByOrNull(loadControlType)
            if (lcDef != null) {
                val sclMethod = lcDef.methods.firstOrNull { m ->
                    (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type.startsWith("L") &&
                        m.returnType == "Z" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is StringReference && ref.string == "DefaultLoadControl"
                        } == true
                }
                if (sclMethod != null) {
                    val lpType = sclMethod.parameters[0].type
                    val bufDurField = classDefByOrNull(lpType)?.fields?.firstOrNull { it.type == "J" }?.name ?: ""
                    if (bufDurField.isNotEmpty()) {
                        mutableClassDefBy(lcDef).methods.firstOrNull {
                            it.name == sclMethod.name && it.parameters.size == 1 && it.parameters[0].type == lpType && it.returnType == "Z"
                        }?.let { mScl ->
                            if ((mScl.implementation?.registerCount ?: 0) <= 16) {
                                mScl.addInstructions(
                                    0,
                                    """
                                    iget-wide v0, p1, $lpType->$bufDurField:J
                                    invoke-static {p0, v0, v1}, $MEDIA_TOOLS_CLASS->shouldBlockPausedPrefetch(Ljava/lang/Object;J)Z
                                    move-result v0
                                    if-eqz v0, :vg_keep_lc
                                    const/4 v0, 0x0
                                    return v0
                                    :vg_keep_lc
                                    nop
                                    """.trimIndent(),
                                )
                                hookedLcBlock = true
                            }
                        }
                    }
                }
            }
        }

        // 50c. FileStreamLoadOperation (i94) stream tracking + Utilities.stageQueue discovery
        var streamOpType = ""
        var streamFlField = ""
        if (fileLoadOpType != null) {
            classDefForEach { cls ->
                if (streamOpType.isNotEmpty()) return@classDefForEach
                val flField = cls.fields.firstOrNull { it.type == fileLoadOpType } ?: return@classDefForEach
                val closeM = cls.methods.firstOrNull { m ->
                    m.name == "close" && m.parameters.isEmpty() && m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference
                            ref is StringReference && ref.string == "FileStreamLoadOperation "
                        } == true
                } ?: return@classDefForEach
                streamOpType = cls.type
                streamFlField = flField.name
                val cInsns = closeM.implementation?.instructions?.toList().orEmpty()
                for (i in cInsns.indices) {
                    val fr = (cInsns[i] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (cInsns[i].opcode == Opcode.SGET_OBJECT && fr.definingClass == "Lorg/telegram/messenger/Utilities;") {
                        val dqType = fr.type
                        for (j in (i + 1) until minOf(cInsns.size, i + 12)) {
                            val mr = (cInsns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (cInsns[j].opcode == Opcode.INVOKE_VIRTUAL &&
                                mr.definingClass == dqType &&
                                mr.parameterTypes == listOf("Ljava/lang/Runnable;")
                            ) {
                                utilStageQueueField = fr.name
                                dispatchQueuePostName = mr.name
                                break
                            }
                        }
                        if (utilStageQueueField.isNotEmpty()) break
                    }
                }
            }
        }
        if (streamOpType.isNotEmpty() && streamFlField.isNotEmpty() && fileLoadOpType != null) {
            val mStream = mutableClassDefBy(streamOpType)
            var hookedAssignCount = 0
            for (m in mStream.methods) {
                if (m.name == "open" || m.name == "read") {
                    val insns = m.implementation?.instructions?.toList().orEmpty()
                    val iputs = insns.indices.filter { idx ->
                        val insn = insns[idx]
                        val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        insn.opcode == Opcode.IPUT_OBJECT && fr != null && fr.definingClass == streamOpType && fr.name == streamFlField && fr.type == fileLoadOpType
                    }
                    for (idx in iputs.reversed()) {
                        val valReg = (insns[idx] as? TwoRegisterInstruction)?.registerA ?: -1
                        if (valReg >= 0) {
                            val callInsn = if (valReg in 0..15) {
                                "invoke-static {v$valReg}, $MEDIA_TOOLS_CLASS->onStreamLoadOpActive(Ljava/lang/Object;)V"
                            } else {
                                "invoke-static/range {v$valReg .. v$valReg}, $MEDIA_TOOLS_CLASS->onStreamLoadOpActive(Ljava/lang/Object;)V"
                            }
                            m.addInstructions(idx + 1, callInsn)
                            hookedAssignCount++
                        }
                    }
                }
            }
            hookedStreamOp = hookedAssignCount > 0
        }

        // 50d. FileLoadOperation.startDownloadRequest(int) guard for paused streaming ops
        if (fileLoadOpType != null) {
            val mFl = mutableClassDefBy(fileLoadOpType!!)
            mFl.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "I" &&
                    m.returnType == "V" &&
                    (m.implementation?.instructions?.count() ?: 0) > 300 &&
                    m.implementation?.instructions?.any { insn ->
                        val mr = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        mr != null && mr.definingClass.contains("ConnectionsManager")
                    } == true
            }?.let { mStartReq ->
                flStartDlReqName = mStartReq.name
                mStartReq.addInstructions(
                    0,
                    """
                    invoke-static/range {p0 .. p0}, $MEDIA_TOOLS_CLASS->shouldBlockStreamDownloadRequest(Ljava/lang/Object;)Z
                    move-result v0
                    if-eqz v0, :vg_allow_dl_req
                    return-void
                    :vg_allow_dl_req
                    nop
                    """.trimIndent(),
                )
                hookedFlReq = true
            }
            // Discover FileLoadOperation.pause()V (j) and paused:Z (Z) structurally
            mFl.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    m.parameters.isEmpty() &&
                    m.returnType == "V" &&
                    (m.implementation?.instructions?.count() ?: 999) < 25 &&
                    m.implementation?.instructions?.any { insn ->
                        val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        insn.opcode == Opcode.IPUT_BOOLEAN && fr != null && fr.definingClass == fileLoadOpType
                    } == true &&
                    m.implementation?.instructions?.any { insn ->
                        val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        insn.opcode == Opcode.IPUT_WIDE && fr != null && fr.definingClass == fileLoadOpType
                    } == true &&
                    m.implementation?.instructions?.any { insn ->
                        val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        insn.opcode == Opcode.SGET_OBJECT && fr != null && fr.definingClass == "Lorg/telegram/messenger/Utilities;"
                    } == true
            }?.let { mPause ->
                flPauseName = mPause.name
                flPausedField = mPause.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (insn.opcode == Opcode.IPUT_BOOLEAN && fr != null && fr.definingClass == fileLoadOpType) fr.name else null
                } ?: ""
                // Discover b74 Runnable -> FileLoader.getInstance(op.R).cancelLoadFile(..., op.r) structurally
                val b74Type = mPause.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    val tr = (insn as? ReferenceInstruction)?.reference as? TypeReference
                    if (insn.opcode == Opcode.NEW_INSTANCE && tr != null) tr.type else null
                } ?: ""
                if (b74Type.isNotEmpty()) {
                    val b74Def = classDefByOrNull(b74Type)
                    val runM = b74Def?.methods?.firstOrNull { it.name == "run" && it.parameters.isEmpty() }
                    val rInsns = runM?.implementation?.instructions?.toList().orEmpty()
                    for (i in rInsns.indices) {
                        val mr = (rInsns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (rInsns[i].opcode == Opcode.INVOKE_VIRTUAL && mr.definingClass == fileLoadOpType && mr.name == flPauseName) {
                            for (j in (i + 1) until minOf(rInsns.size, i + 18)) {
                                val insn = rInsns[j]
                                val ref = (insn as? ReferenceInstruction)?.reference
                                if (insn.opcode == Opcode.IGET && ref is FieldReference && ref.definingClass == fileLoadOpType && ref.type == "I" && flAccountField.isEmpty()) {
                                    flAccountField = ref.name
                                } else if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference && ref.definingClass == fileLoadOpType && ref.type == "Ljava/lang/String;" && flFileNameField.isEmpty()) {
                                    flFileNameField = ref.name
                                } else if (insn.opcode == Opcode.INVOKE_STATIC && ref is MethodReference && ref.parameterTypes == listOf("I") && ref.returnType == ref.definingClass && fileLoaderClassName.isEmpty()) {
                                    fileLoaderClassName = ref.definingClass.removePrefix("L").removeSuffix(";").replace('/', '.')
                                    fileLoaderGetInstName = ref.name
                                } else if ((insn.opcode == Opcode.INVOKE_VIRTUAL || insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE) && ref is MethodReference && ref.parameterTypes.size == 6 && ref.returnType == "V" && fileLoaderCancelName.isEmpty()) {
                                    fileLoaderCancelName = ref.name
                                }
                            }
                            if (fileLoaderCancelName.isNotEmpty()) break
                        }
                    }
                }
            }
            // Discover FileLoadOperation.clearOperation(RequestInfo, boolean, boolean) (c) structurally
            mFl.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    m.parameters.size == 3 &&
                    m.parameters[0].type.startsWith("L") &&
                    m.parameters[1].type == "Z" &&
                    m.parameters[2].type == "Z" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val mr = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        mr != null && mr.definingClass.contains("ConnectionsManager") && mr.name == "cancelRequest"
                    } == true
            }?.let { mClear ->
                flClearOpName = mClear.name
            }
        }

        // 50e. PhotoViewer WindowView field for compact Video Speed & Buffer HUD
        if (pvClsDef != null && pvWindowViewType != null) {
            pvWindowViewFieldInPv = pvClsDef.fields.firstOrNull { it.type == pvWindowViewType }?.name ?: ""
        }

        // 50f. Configurable double-tap video seek step (sq4 handler + PhotoViewer tail guard)
        var dtClassType = ""
        var dtMethodName = ""
        var dtMethodParams: List<String> = emptyList()
        var dtMethodRet = ""
        classDefForEach { cls ->
            if (dtClassType.isNotEmpty() || cls.type == "Lorg/telegram/ui/PhotoViewer;") return@classDefForEach
            for (m in cls.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                var callsPvMotion = false
                var has10k = false
                var hasSeconds = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (ref is MethodReference && ref.definingClass == "Lorg/telegram/ui/PhotoViewer;" &&
                        ref.parameterTypes == listOf("Landroid/view/MotionEvent;") && ref.returnType == "Z"
                    ) {
                        callsPvMotion = true
                    } else if (ref is StringReference && ref.string == "Seconds") {
                        hasSeconds = true
                    } else if ((insn as? WideLiteralInstruction)?.wideLiteral == 10000L) {
                        has10k = true
                    }
                }
                if (callsPvMotion && has10k && hasSeconds) {
                    dtClassType = cls.type
                    dtMethodName = m.name
                    dtMethodParams = m.parameters.map { it.type.toString() }
                    dtMethodRet = m.returnType
                    break
                }
            }
        }
        if (dtClassType.isNotEmpty() && dtMethodName.isNotEmpty()) {
            mutableClassDefBy(dtClassType).methods.firstOrNull { m ->
                m.name == dtMethodName && m.returnType == dtMethodRet && m.parameters.map { it.type.toString() } == dtMethodParams
            }?.let { mDt ->
                val insns = mDt.implementation?.instructions?.toList().orEmpty()
                val patches = mutableListOf<Pair<Int, String>>()
                for (i in insns.indices) {
                    val wl = (insns[i] as? WideLiteralInstruction)?.wideLiteral ?: continue
                    val regA = (insns[i] as? OneRegisterInstruction)?.registerA ?: continue
                    if (wl == 10000L) {
                        patches.add(
                            i + 1 to """
                            invoke-static {}, $MEDIA_TOOLS_CLASS->getDoubleTapSeekMs()J
                            move-result-wide v$regA
                            """.trimIndent(),
                        )
                    } else if (wl == -9000L) {
                        patches.add(
                            i + 1 to """
                            invoke-static {}, $MEDIA_TOOLS_CLASS->getDoubleTapSeekNegThresholdMs()J
                            move-result-wide v$regA
                            """.trimIndent(),
                        )
                    }
                }
                if (patches.isNotEmpty()) {
                    for ((idx, smali) in patches.sortedByDescending { it.first }) {
                        mDt.addInstructions(idx, smali)
                    }
                    hookedDtMain = true
                }
            }
        }

        if (pvClsDef != null) {
            val mPv = mutableClassDefBy(pvClsDef)
            mPv.methods.firstOrNull { m ->
                (m.accessFlags and AccessFlags.STATIC.value) == 0 &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/view/MotionEvent;" &&
                    m.returnType == "Z" &&
                    m.implementation?.instructions?.any { (it as? WideLiteralInstruction)?.wideLiteral == 15000L } == true &&
                    m.implementation?.instructions?.any { (it as? WideLiteralInstruction)?.wideLiteral == 10000L } == true
            }?.let { mTail ->
                val insns = mTail.implementation?.instructions?.toList().orEmpty()
                val idx10k = insns.indexOfFirst { (it as? WideLiteralInstruction)?.wideLiteral == 10000L }
                if (idx10k >= 0) {
                    val regA = (insns[idx10k] as? OneRegisterInstruction)?.registerA ?: -1
                    if (regA >= 0) {
                        mTail.addInstructions(
                            idx10k + 1,
                            """
                            invoke-static {}, $MEDIA_TOOLS_CLASS->getDoubleTapSeekMinTailMs()J
                            move-result-wide v$regA
                            """.trimIndent(),
                        )
                        hookedDtTail = true
                    }
                }
            }
        }

        val prefetchStatus = if (hookedLcReg && hookedVpLifecycle && hookedLcBlock && hookedStreamOp && hookedFlReq && utilStageQueueField.isNotEmpty() && dispatchQueuePostName.isNotEmpty() && flClearOpName.isNotEmpty() && fileLoaderCancelName.isNotEmpty()) {
            "ok"
        } else {
            "part($hookedLcReg/$hookedVpLifecycle/$hookedLcBlock/$hookedStreamOp/$hookedFlReq/${utilStageQueueField.isNotEmpty()}/${dispatchQueuePostName.isNotEmpty()})"
        }
        val hudStatus = if (pvWindowViewFieldInPv.isNotEmpty() && vpGetBufPosName.isNotEmpty() && vpGetCurPosName.isNotEmpty() && vpGetDurName.isNotEmpty()) {
            "ok"
        } else {
            "part(${pvWindowViewFieldInPv.isNotEmpty()}/${vpGetBufPosName.isNotEmpty()}/${vpGetCurPosName.isNotEmpty()}/${vpGetDurName.isNotEmpty()})"
        }
        // 49. Stage 3.2: Disable proximity sensor for voice messages & video notes (does not affect VoIP calls)
        var hookedProxSensorChanged = false
        var hookedProxStartSensors = false
        if (mediaCtrlDef != null) {
            val mutMc = mutableClassDefBy(mediaCtrlDef)
            // 49a. Unobfuscated SensorEventListener.onSensorChanged(SensorEvent)V
            mutMc.methods.firstOrNull { method ->
                method.name == "onSensorChanged" &&
                    method.parameters.size == 1 &&
                    method.parameters[0].type == "Landroid/hardware/SensorEvent;" &&
                    method.returnType == "V"
            }?.let { m ->
                m.addInstructions(
                    0,
                    """
                    invoke-static {}, $MEDIA_TOOLS_CLASS->shouldDisableProximitySensor()Z
                    move-result v0
                    if-eqz v0, :vg_allow_sensor_changed
                    return-void
                    :vg_allow_sensor_changed
                    nop
                    """.trimIndent(),
                )
                hookedProxSensorChanged = true
            }
            // 49b. Structural match for MediaController.startRaiseToEarSensors(ChatActivity)V
            mutMc.methods.firstOrNull { method ->
                if (method.parameters.size != 1 || method.returnType != "V") return@firstOrNull false
                val p0 = method.parameters[0].type
                if (!p0.startsWith("L") || p0.startsWith("Landroid/") || p0.startsWith("Ljava/")) return@firstOrNull false
                val insns = method.implementation?.instructions ?: return@firstOrNull false
                var sensorFieldReads = 0
                var readsUtilities = false
                var writesBool = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference && ref.type == "Landroid/hardware/Sensor;") {
                        sensorFieldReads++
                    } else if (insn.opcode == Opcode.SGET_OBJECT && ref is FieldReference && ref.definingClass == "Lorg/telegram/messenger/Utilities;") {
                        readsUtilities = true
                    } else if (insn.opcode == Opcode.IPUT_BOOLEAN && ref is FieldReference && ref.definingClass == "Lorg/telegram/messenger/MediaController;") {
                        writesBool = true
                    }
                }
                sensorFieldReads >= 2 && readsUtilities && writesBool
            }?.let { m ->
                m.addInstructions(
                    0,
                    """
                    invoke-static {}, $MEDIA_TOOLS_CLASS->shouldDisableProximitySensor()Z
                    move-result v0
                    if-eqz v0, :vg_allow_start_prox
                    return-void
                    :vg_allow_start_prox
                    nop
                    """.trimIndent(),
                )
                hookedProxStartSensors = true
            }
        }
        val proxStatus = if (hookedProxSensorChanged && hookedProxStartSensors) "ok" else "part($hookedProxSensorChanged/$hookedProxStartSensors)"

        val dtSeekStatus = if (hookedDtMain && hookedDtTail) "ok" else "part($hookedDtMain/$hookedDtTail)"

        // -------------------------------------------------------------------------
        // Stage 4.1: Audio Player (Bottom Action Dock + Vortex Player + Sleep Timer + Synced Lyrics)
        // -------------------------------------------------------------------------
        var mcAudioPlayerFieldName = ""
        var mcIsPausedMethodName = ""
        var mcGetCurPosMethodName = ""
        var mcSeekToProgressMethodName = ""
        var mcSetPlaybackSpeedMethodName = ""
        var mcPlaybackSpeedFieldName = ""
        var mcPlaylistFieldName = ""
        var mcPlayMessageMethodName = ""
        var msgOwnerFieldName = ""
        var alertAddProfileFieldName = ""
        var alertInProfileFieldName = ""
        var alertButtonsFieldName = ""
        var alertCoverViewFieldName = ""
        var hookedAudioCreated = false

        if (mcClsDef != null && vpType.isNotEmpty()) {
            // 1. MediaController.audioPlayer field (first IGET_OBJECT of vpType in pauseMessage)
            if (mcPauseMessageName.isNotEmpty()) {
                val pm = mcClsDef.methods.firstOrNull {
                    it.name == mcPauseMessageName && it.parameters.size == 2 && it.parameters[1].type == "Z"
                }
                pm?.implementation?.instructions?.forEach { insn ->
                    if (mcAudioPlayerFieldName.isNotEmpty()) return@forEach
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference &&
                        ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                        ref.type == vpType
                    ) {
                        mcAudioPlayerFieldName = ref.name
                    }
                }
            }
            // 2. MediaController.isMessagePaused()Z (short ()Z method reading >= 2 Z fields, no invokes)
            mcIsPausedMethodName = mcClsDef.methods.firstOrNull { m ->
                if (m.parameters.isNotEmpty() || m.returnType != "Z") return@firstOrNull false
                val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                if (insns.size > 15) return@firstOrNull false
                var zReads = 0
                var hasInvoke = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (insn.opcode == Opcode.IGET_BOOLEAN && ref is FieldReference &&
                        ref.definingClass == "Lorg/telegram/messenger/MediaController;"
                    ) {
                        zReads++
                    } else if (insn.opcode.name.startsWith("INVOKE_")) {
                        hasInvoke = true
                    }
                }
                zReads >= 2 && !hasInvoke
            }?.name ?: ""
            // 3. MediaController.getAudioPlayerCurrentPosition(MessageObject)J
            if (msgObjType != null && mcPlayingMsgFieldName.isNotEmpty() && mcAudioPlayerFieldName.isNotEmpty() && vpGetCurPosName.isNotEmpty()) {
                mcGetCurPosMethodName = mcClsDef.methods.firstOrNull { m ->
                    if (m.parameters.size != 1 || m.parameters[0].type != msgObjType || m.returnType != "J") return@firstOrNull false
                    val insns = m.implementation?.instructions ?: return@firstOrNull false
                    var readsPlaying = false
                    var readsPlayer = false
                    var callsCurPos = false
                    for (insn in insns) {
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference && ref.definingClass == "Lorg/telegram/messenger/MediaController;") {
                            if (ref.name == mcPlayingMsgFieldName) readsPlaying = true
                            if (ref.name == mcAudioPlayerFieldName) readsPlayer = true
                        } else if (insn.opcode == Opcode.INVOKE_VIRTUAL && ref is MethodReference &&
                            ref.definingClass == vpType && ref.name == vpGetCurPosName
                        ) {
                            callsCurPos = true
                        }
                    }
                    readsPlaying && readsPlayer && callsCurPos
                }?.name ?: ""
            }
            // 4. MediaController.seekToProgress(MessageObject, float)V
            if (msgObjType != null) {
                mcSeekToProgressMethodName = mcClsDef.methods.firstOrNull { m ->
                    if (m.parameters.size != 2 || m.parameters[0].type != msgObjType || m.parameters[1].type != "F") {
                        return@firstOrNull false
                    }
                    if (m.returnType != "V" && m.returnType != "Z") return@firstOrNull false
                    val insns = m.implementation?.instructions ?: return@firstOrNull false
                    insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference &&
                            ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                            (ref.name == mcAudioPlayerFieldName || ref.name == mcPlayingMsgFieldName)
                    }
                }?.name ?: ""
            }
            // 5. MediaController.setPlaybackSpeed(boolean, float)V + playbackSpeed float field
            val setSpeedM = mcClsDef.methods.firstOrNull { m ->
                if (m.parameters.size != 2 || m.parameters[0].type != "Z" || m.parameters[1].type != "F" || m.returnType != "V") {
                    return@firstOrNull false
                }
                val insns = m.implementation?.instructions ?: return@firstOrNull false
                insns.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    insn.opcode == Opcode.IPUT && ref is FieldReference &&
                        ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                        ref.type == "F"
                }
            }
            if (setSpeedM != null) {
                mcSetPlaybackSpeedMethodName = setSpeedM.name
                val speedField = setSpeedM.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (insn.opcode == Opcode.IPUT && ref is FieldReference &&
                        ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                        ref.type == "F"
                    ) ref.name else null
                }
                if (speedField != null) mcPlaybackSpeedFieldName = speedField
            }
            // 6. MediaController.playMessage(MessageObject)Z (writes mcPlayingMsgFieldName)
            if (msgObjType != null && mcPlayingMsgFieldName.isNotEmpty()) {
                mcPlayMessageMethodName = mcClsDef.methods.firstOrNull { m ->
                    if (m.parameters.size != 1 || m.parameters[0].type != msgObjType || m.returnType != "Z") {
                        return@firstOrNull false
                    }
                    val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    if (insns.size < 40) return@firstOrNull false
                    insns.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        insn.opcode == Opcode.IPUT_OBJECT && ref is FieldReference &&
                            ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                            ref.name == mcPlayingMsgFieldName
                    }
                }?.name ?: ""
            }
        }

        // 7. MessageObject.messageOwner field (TLRPC$Message)
        if (msgObjType != null) {
            classDefForEach { cls ->
                if (cls.type != msgObjType) return@classDefForEach
                msgOwnerFieldName = cls.fields.firstOrNull {
                    it.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;"
                }?.name ?: ""
            }
        }

        // 8. AudioPlayerAlert.<init> hook for Bottom Action Dock & Fullscreen Vortex Player
        if (audioAlertType != null) {
            val alertMut = mutableClassDefBy(audioAlertType!!)
            alertButtonsFieldName = alertMut.fields.firstOrNull { it.type == "[Landroid/view/View;" }?.name ?: ""
            for (fld in alertMut.fields) {
                if (alertCoverViewFieldName.isNotEmpty()) break
                if (!fld.type.startsWith("L") || fld.type.startsWith("Landroid/") || fld.type.startsWith("Ljava/")) continue
                val fDef = classDefByOrNull(fld.type) ?: continue
                val hasImgRec = fDef.methods.any {
                    it.name == "getImageReceiver" && it.parameters.isEmpty() &&
                        it.returnType == "Lorg/telegram/messenger/ImageReceiver;"
                }
                if (hasImgRec) {
                    alertCoverViewFieldName = fld.name
                }
            }

            val alertCtor = alertMut.methods.firstOrNull { m ->
                m.name == "<init>" && m.parameters.isNotEmpty() && m.parameters[0].type == "Landroid/app/Activity;"
            }
            val ctorInsns = alertCtor?.implementation?.instructions?.toList()
            if (alertCtor != null && ctorInsns != null) {
                // Discover MediaController.playlist ArrayList field read in AudioPlayerAlert.<init>
                for (insn in ctorInsns) {
                    if (mcPlaylistFieldName.isNotEmpty()) break
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference &&
                        ref.definingClass == "Lorg/telegram/messenger/MediaController;" &&
                        ref.type == "Ljava/util/ArrayList;"
                    ) {
                        mcPlaylistFieldName = ref.name
                    }
                }

                var profileBtnType = ""
                var addProfileIdx = -1
                for (i in ctorInsns.indices) {
                    val insn = ctorInsns[i]
                    if (insn.opcode != Opcode.IPUT_OBJECT) continue
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (ref.definingClass != audioAlertType) continue
                    var has42Dp = false
                    var hasBottomFill = false
                    for (j in (i + 1) until minOf(ctorInsns.size, i + 45)) {
                        val lit = (ctorInsns[j] as? NarrowLiteralInstruction)?.narrowLiteral
                        if (lit == 0x42280000) has42Dp = true
                        if (lit == 0x57) hasBottomFill = true
                    }
                    if (has42Dp && hasBottomFill) {
                        alertAddProfileFieldName = ref.name
                        profileBtnType = ref.type
                        addProfileIdx = i
                        break
                    }
                }
                if (addProfileIdx >= 0 && profileBtnType.isNotEmpty()) {
                    for (i in (addProfileIdx + 1) until minOf(ctorInsns.size, addProfileIdx + 60)) {
                        val insn = ctorInsns[i]
                        if (insn.opcode != Opcode.IPUT_OBJECT) continue
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (ref.definingClass == audioAlertType && ref.type == profileBtnType && ref.name != alertAddProfileFieldName) {
                            alertInProfileFieldName = ref.name
                            break
                        }
                    }
                }
                if (alertAddProfileFieldName.isNotEmpty()) {
                    val retIndices = ctorInsns.indices.filter { ctorInsns[it].opcode == Opcode.RETURN_VOID }
                    for (retIdx in retIndices.asReversed()) {
                        alertCtor.addInstructions(
                            retIdx,
                            "invoke-static/range {p0 .. p0}, $AUDIO_PLAYER_CLASS->onAudioPlayerCreated(Ljava/lang/Object;)V",
                        )
                        hookedAudioCreated = true
                    }
                }
            }
        }

        val audioPlayerStatus = if (hookedAudioCreated && alertAddProfileFieldName.isNotEmpty()) {
            "ok(dock=$hookedAudioCreated,profile=${alertInProfileFieldName.isNotEmpty()},pos=${mcGetCurPosMethodName.isNotEmpty()},seek=${mcSeekToProgressMethodName.isNotEmpty()},speed=${mcSetPlaybackSpeedMethodName.isNotEmpty() && mcPlaybackSpeedFieldName.isNotEmpty()},queue=${mcPlaylistFieldName.isNotEmpty() && mcPlayMessageMethodName.isNotEmpty()},btns=${alertButtonsFieldName.isNotEmpty()},cover=${alertCoverViewFieldName.isNotEmpty()},vol=${mcAudioPlayerFieldName.isNotEmpty()})"
        } else {
            "part(dock=$hookedAudioCreated,add=${alertAddProfileFieldName.isNotEmpty()},in=${alertInProfileFieldName.isNotEmpty()},seek=${mcSeekToProgressMethodName.isNotEmpty()},speed=${mcSetPlaybackSpeedMethodName.isNotEmpty()},btns=${alertButtonsFieldName.isNotEmpty()},cover=${alertCoverViewFieldName.isNotEmpty()})"
        }
        val packedAudioPlayerBridge = listOf(
            audioPlayerStatus,
            mcGetInstanceName,
            mcPauseMessageName,
            mcPlayingMsgFieldName,
            mcAudioPlayerFieldName,
            mcIsPausedMethodName,
            mcGetCurPosMethodName,
            mcSeekToProgressMethodName,
            mcSetPlaybackSpeedMethodName,
            mcPlaybackSpeedFieldName,
            mcPlaylistFieldName,
            mcPlayMessageMethodName,
            vpSetVolumeName,
            msgOwnerFieldName,
            alertAddProfileFieldName,
            alertInProfileFieldName,
            alertButtonsFieldName,
            alertCoverViewFieldName,
        ).joinToString("|")

        // 51. Stage 5.2b part 2: Auto-preserve album caption on photo reorder (PreviewGroupsView.applyReorder)
        var reorderMeta = ""
        val photoLayoutType = "Lorg/telegram/ui/Components/ChatAttachAlertPhotoLayout;"
        var previewGroupsClsType = ""
        var applyReorderMethodName = ""
        classDefForEach { cls ->
            if (previewGroupsClsType.isNotEmpty()) return@classDefForEach
            for (m in cls.methods) {
                if (m.parameters.size != 2 || m.parameters[0].type != photoLayoutType || m.parameters[1].type != "Z" || m.returnType != "V") continue
                val insns = m.implementation?.instructions?.toList() ?: continue
                val hasMapClear = insns.any {
                    val r = (it as? ReferenceInstruction)?.reference as? MethodReference
                    r != null && r.definingClass == "Ljava/util/HashMap;" && r.name == "clear"
                }
                val hasListAddAll = insns.any {
                    val r = (it as? ReferenceInstruction)?.reference as? MethodReference
                    r != null && r.definingClass == "Ljava/util/ArrayList;" && r.name == "addAll"
                }
                if (hasMapClear && hasListAddAll) {
                    previewGroupsClsType = cls.type
                    applyReorderMethodName = m.name
                    break
                }
            }
        }
        if (previewGroupsClsType.isNotEmpty() && applyReorderMethodName.isNotEmpty()) {
            val mutPg = mutableClassDefBy(previewGroupsClsType)
            val applyM = mutPg.methods.firstOrNull {
                it.name == applyReorderMethodName && it.parameters.size == 2 &&
                    it.parameters[0].type == photoLayoutType && it.parameters[1].type == "Z"
            }
            if (applyM != null) {
                val insns = applyM.implementation!!.instructions.toList()
                var selPhotosF = ""
                var selOrderF = ""
                var addAllIdx = -1
                for (i in insns.indices) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference
                    if (insns[i].opcode == Opcode.SGET_OBJECT && ref is FieldReference && ref.definingClass == photoLayoutType) {
                        if (ref.type == "Ljava/util/HashMap;" && selPhotosF.isEmpty()) selPhotosF = ref.name
                        if (ref.type == "Ljava/util/ArrayList;" && selOrderF.isEmpty()) selOrderF = ref.name
                    }
                    if (addAllIdx < 0 && selOrderF.isNotEmpty() && ref is MethodReference &&
                        ref.definingClass == "Ljava/util/ArrayList;" && ref.name == "addAll"
                    ) {
                        addAllIdx = i
                    }
                }
                // Discover MediaEditState caption (CharSequence) & entities (ArrayList) fields from ChatAttachAlertPhotoLayout
                var captionF = ""
                var entitiesF = ""
                val plClassDef = classDefByOrNull(photoLayoutType)
                if (plClassDef != null) {
                    for (m in plClassDef.methods) {
                        if (captionF.isNotEmpty() && entitiesF.isNotEmpty()) break
                        val mInsns = m.implementation?.instructions ?: continue
                        for (insn in mInsns) {
                            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (ref.definingClass == photoLayoutType || ref.definingClass.startsWith("Landroid/") || ref.definingClass.startsWith("Ljava/")) continue
                            if (ref.type == "Ljava/lang/CharSequence;" && captionF.isEmpty()) {
                                val ownerDef = classDefByOrNull(ref.definingClass)
                                val hasEntitiesList = ownerDef?.instanceFields?.any { it.type == "Ljava/util/ArrayList;" } == true
                                if (hasEntitiesList) {
                                    captionF = ref.name
                                    entitiesF = ownerDef!!.instanceFields.first { it.type == "Ljava/util/ArrayList;" }.name
                                    break
                                }
                            }
                        }
                    }
                }
                if (selPhotosF.isNotEmpty() && selOrderF.isNotEmpty() && addAllIdx >= 0) {
                    reorderMeta = "$selPhotosF|$selOrderF|$captionF|$entitiesF"
                    // Insert after addAll first (higher index), then at index 0
                    applyM.addInstructions(
                        addAllIdx + 1,
                        "invoke-static/range {p1 .. p1}, $MEDIA_TOOLS_CLASS->onAfterApplyPhotoReorder(Ljava/lang/Object;)V",
                    )
                    applyM.addInstructions(
                        0,
                        "invoke-static/range {p1 .. p1}, $MEDIA_TOOLS_CLASS->onBeforeApplyPhotoReorder(Ljava/lang/Object;)V",
                    )
                }
            }
        }

        // 52. Stage 5.2b part 2: Play GIFs as video in PhotoViewer (seekbar, pause & speed controls)
        // Redirect PhotoViewer's MessageObject.isVideo / isVideoMessage / isVideoDocument calls to
        // VortexGramMediaTools.isVideoOrGifObj/Msg/Doc so MP4 GIFs (isNewGif) use the full VideoPlayer
        // inside PhotoViewer without affecting ChatActivity bubbles or the GIFs panel.
        var gifMsgObjType = ""
        var gifIsVideoObjMethod = ""
        var gifIsVideoMsgMethod = ""
        var gifIsVideoDocMethod = ""
        var gifIsNewGifObjMethod = ""
        var gifIsNewGifDocMethod = ""
        var gifGetMediaMethod = ""
        var gifObjHits = 0
        var gifMsgHits = 0
        var gifDocHits = 0

        val pvGifDef = classDefByOrNull("Lorg/telegram/ui/PhotoViewer;")
        if (pvGifDef != null) {
            val mutPv = mutableClassDefBy(pvGifDef)
            // 52a. Discover MessageObject class (Lw07;) from PhotoViewer.openPhoto (9 params, returns V)
            val openPhotoM = pvGifDef.methods.firstOrNull { m ->
                m.parameters.size == 9 &&
                    m.parameters[1].type == "Lorg/telegram/tgnet/TLRPC\$FileLocation;" &&
                    m.parameters[4].type == "Ljava/util/ArrayList;" &&
                    m.parameters[7].type == "I" &&
                    m.returnType == "V"
            }
            if (openPhotoM != null) {
                gifMsgObjType = openPhotoM.parameters[0].type
            }

            // 52b. Discover real isNewGif / isVideo methods inside MessageObject via structural fingerprints
            val msgObjDef = if (gifMsgObjType.isNotEmpty()) classDefByOrNull(gifMsgObjType) else null
            if (msgObjDef != null) {
                for (m in msgObjDef.methods) {
                    val isStatic = (m.accessFlags and AccessFlags.STATIC.value) != 0
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    if (isStatic && m.parameters.size == 1 &&
                        m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC\$Document;" &&
                        m.returnType == "Z"
                    ) {
                        var hasMp4 = false
                        var hasMkv = false
                        var hasAnim = false
                        var hasVidAttr = false
                        var has1280 = false
                        for (insn in insns) {
                            val ref = (insn as? ReferenceInstruction)?.reference
                            if (ref is StringReference) {
                                if (ref.string == "video/mp4") hasMp4 = true
                                if (ref.string == "video/x-matroska") hasMkv = true
                            }
                            if (ref is TypeReference) {
                                if (ref.type == "Lorg/telegram/tgnet/TLRPC\$TL_documentAttributeAnimated;") hasAnim = true
                                if (ref.type == "Lorg/telegram/tgnet/TLRPC\$TL_documentAttributeVideo;") hasVidAttr = true
                            }
                            if (insn is NarrowLiteralInstruction && insn.narrowLiteral == 0x500) {
                                has1280 = true
                            }
                        }
                        if (hasMp4 && hasAnim && hasVidAttr && has1280 && gifIsNewGifDocMethod.isEmpty()) {
                            gifIsNewGifDocMethod = m.name
                        }
                        if (hasMkv && hasAnim && hasVidAttr && gifIsVideoDocMethod.isEmpty()) {
                            gifIsVideoDocMethod = m.name
                        }
                    }
                }

                if (gifIsNewGifDocMethod.isNotEmpty() && gifIsVideoDocMethod.isNotEmpty()) {
                    for (m in msgObjDef.methods) {
                        val isStatic = (m.accessFlags and AccessFlags.STATIC.value) != 0
                        val insns = m.implementation?.instructions?.toList() ?: continue
                        if (!isStatic && m.parameters.isEmpty() && m.returnType == "Z" && gifIsNewGifObjMethod.isEmpty()) {
                            val callsNewGifDoc = insns.any {
                                val r = (it as? ReferenceInstruction)?.reference as? MethodReference
                                r != null && r.definingClass == gifMsgObjType && r.name == gifIsNewGifDocMethod &&
                                    r.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC\$Document;")
                            }
                            if (callsNewGifDoc) {
                                gifIsNewGifObjMethod = m.name
                            }
                        }
                        if (isStatic && m.parameters.size == 1 &&
                            m.parameters[0].type == "Lorg/telegram/tgnet/TLRPC\$Message;" &&
                            m.returnType == "Z" && gifIsVideoMsgMethod.isEmpty()
                        ) {
                            val callsVidDoc = insns.any {
                                val r = (it as? ReferenceInstruction)?.reference as? MethodReference
                                r != null && r.definingClass == gifMsgObjType && r.name == gifIsVideoDocMethod &&
                                    r.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC\$Document;")
                            }
                            if (callsVidDoc) {
                                gifIsVideoMsgMethod = m.name
                                // Also discover getMedia(TLRPC$Message)TLRPC$MessageMedia inside isVideoMessage
                                for (insn in insns) {
                                    val r = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                    if (insn.opcode == Opcode.INVOKE_STATIC && r != null &&
                                        r.definingClass == gifMsgObjType &&
                                        r.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC\$Message;") &&
                                        r.returnType == "Lorg/telegram/tgnet/TLRPC\$MessageMedia;"
                                    ) {
                                        gifGetMediaMethod = r.name
                                        break
                                    }
                                }
                            }
                        }
                    }

                    if (gifIsVideoMsgMethod.isNotEmpty()) {
                        for (m in msgObjDef.methods) {
                            val isStatic = (m.accessFlags and AccessFlags.STATIC.value) != 0
                            val insns = m.implementation?.instructions?.toList() ?: continue
                            if (!isStatic && m.parameters.isEmpty() && m.returnType == "Z" && insns.size <= 6) {
                                val callsVidMsg = insns.any {
                                    val r = (it as? ReferenceInstruction)?.reference as? MethodReference
                                    r != null && r.definingClass == gifMsgObjType && r.name == gifIsVideoMsgMethod &&
                                        r.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC\$Message;")
                                }
                                if (callsVidMsg) {
                                    gifIsVideoObjMethod = m.name
                                    break
                                }
                            }
                        }
                    }
                }
            }

            // 52c. Redirect all isVideo() / isVideoMessage() / isVideoDocument() call sites inside PhotoViewer
            if (gifMsgObjType.isNotEmpty() && gifIsVideoObjMethod.isNotEmpty() &&
                gifIsVideoMsgMethod.isNotEmpty() && gifIsVideoDocMethod.isNotEmpty() &&
                gifIsNewGifObjMethod.isNotEmpty() && gifIsNewGifDocMethod.isNotEmpty() &&
                gifGetMediaMethod.isNotEmpty()
            ) {
                for (m in mutPv.methods) {
                    val impl = m.implementation ?: continue
                    val insns = impl.instructions.toList()
                    for (idx in insns.indices) {
                        val insn = insns[idx]
                        val r = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                        if (r.definingClass != gifMsgObjType || r.returnType != "Z") continue

                        val targetHelper = when {
                            (insn.opcode == Opcode.INVOKE_VIRTUAL || insn.opcode == Opcode.INVOKE_VIRTUAL_RANGE) &&
                                r.name == gifIsVideoObjMethod && r.parameterTypes.isEmpty() -> {
                                "isVideoOrGifObj"
                            }
                            (insn.opcode == Opcode.INVOKE_STATIC || insn.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                                r.name == gifIsVideoMsgMethod &&
                                r.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC\$Message;") -> {
                                "isVideoOrGifMsg"
                            }
                            (insn.opcode == Opcode.INVOKE_STATIC || insn.opcode == Opcode.INVOKE_STATIC_RANGE) &&
                                r.name == gifIsVideoDocMethod &&
                                r.parameterTypes == listOf("Lorg/telegram/tgnet/TLRPC\$Document;") -> {
                                "isVideoOrGifDoc"
                            }
                            else -> null
                        } ?: continue

                        val argReg = when (insn) {
                            is FiveRegisterInstruction -> insn.registerC
                            is RegisterRangeInstruction -> insn.startRegister
                            else -> -1
                        }
                        if (argReg < 0) continue

                        m.replaceInstruction(
                            idx,
                            "invoke-static/range {v$argReg .. v$argReg}, $MEDIA_TOOLS_CLASS->$targetHelper(Ljava/lang/Object;)Z",
                        )
                        when (targetHelper) {
                            "isVideoOrGifObj" -> gifObjHits++
                            "isVideoOrGifMsg" -> gifMsgHits++
                            "isVideoOrGifDoc" -> gifDocHits++
                        }
                    }
                }
            }
        }

        val gifMsgObjJavaName = gifMsgObjType.removePrefix("L").removeSuffix(";").replace('/', '.')
        val gifHookStatus = if (gifObjHits > 0 && gifMsgHits > 0 && gifDocHits > 0) {
            "ok($gifObjHits/$gifMsgHits/$gifDocHits)"
        } else {
            "part($gifObjHits/$gifMsgHits/$gifDocHits)"
        }
        val stage3Status = "prefetch=$prefetchStatus,hud=$hudStatus,dtSeek=$dtSeekStatus,prox=$proxStatus,gif=$gifHookStatus"
        val packedStage3Bridge = listOf(
            stage3Status,
            pvWindowViewFieldInPv,
            vpGetBufPosName,
            vpGetCurPosName,
            vpGetDurName,
            flStartDlReqName,
            utilStageQueueField,
            dispatchQueuePostName,
            flPauseName,
            flPausedField,
            flClearOpName,
            flAccountField,
            flFileNameField,
            fileLoaderClassName,
            fileLoaderGetInstName,
            fileLoaderCancelName,
            gifMsgObjJavaName,
            gifIsVideoObjMethod,
            gifIsVideoMsgMethod,
            gifIsVideoDocMethod,
            gifIsNewGifObjMethod,
            gifIsNewGifDocMethod,
            gifGetMediaMethod,
        ).joinToString("|")

        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            """
            const-string v0, "$packedStage3Bridge"
            invoke-static {v0}, $MEDIA_TOOLS_CLASS->registerStage3Bridge(Ljava/lang/String;)V
            const-string v0, "$reorderMeta"
            invoke-static {v0}, $MEDIA_TOOLS_CLASS->registerPhotoReorderMeta(Ljava/lang/String;)V
            const-string v0, "$packedAudioPlayerBridge"
            invoke-static {v0}, $AUDIO_PLAYER_CLASS->registerAudioPlayerBridge(Ljava/lang/String;)V
            const-string v0, "$packedRoundVideoBridge"
            invoke-static {v0}, $MEDIA_TOOLS_CLASS->registerRoundVideoBridge(Ljava/lang/String;)V
            """.trimIndent(),
        )
    }
}
