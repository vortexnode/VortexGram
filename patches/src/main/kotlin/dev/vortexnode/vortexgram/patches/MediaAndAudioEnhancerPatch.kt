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
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val MEDIA_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"
private const val MEDIA_INPUT_TOOLS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramInputTools;"
private const val MEDIA_TOOLS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramMediaTools;"

@Suppress("unused")
val mediaAndAudioEnhancerPatch = bytecodePatch(
    name = "Media & Audio Enhancer",
    description = "Video player, voice & media controls (toggles start OFF):\n• Start fullscreen videos muted (Volume + unmutes, Volume - stays muted)\n• Auto-pause media (independent minimize & screen-lock toggles for Video, Video notes & Voice; skips PiP & music)\n• Default video quality (Best / Auto / 1080p-360p), HD photo default & faster downloads\n• Rear camera for video notes, keep original filenames & hide camera tile in gallery\n• Open voice messages in full music player & disable auto-next voice playback\n• Per-chat auto-download whitelist (allow auto-download only in chosen chats & channels)",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        val HOOKS_CLASS = MEDIA_HOOKS_CLASS
        val INPUT_TOOLS_CLASS = MEDIA_INPUT_TOOLS_CLASS
        val appLoaderDef = findApplicationLoaderDef()

        // 0. Mark Media & Audio Enhancer patch as present in ApplicationLoader.onCreate()V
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
            val m = cls.methods.firstOrNull { method ->
                if (method.parameters.isNotEmpty() || method.returnType != "V") return@firstOrNull false
                val insns = method.implementation?.instructions?.toList() ?: return@firstOrNull false
                var has128k = false
                var has512k = false
                var has2000m = false
                for (insn in insns) {
                    if (insn is WideLiteralInstruction) {
                        when (insn.wideLiteral) {
                            0x20000L -> has128k = true
                            0x80000L -> has512k = true
                            0x7d000000L -> has2000m = true
                        }
                    }
                }
                has128k && has512k && has2000m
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
                                    invoke-static {}, $HOOKS_CLASS->isFasterDownloads()Z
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



        // 23. Media: Disable auto-next voice message (MediaController.cleanupPlayer(Z, Z, Z, Z)V -> clear byVoiceEnd p3)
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
            cleanupMethod?.addInstructions(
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
            val packedVq = "$qOrig|$qW|$qH"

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
    }
}
