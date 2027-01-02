package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val STAGE53_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"

internal fun BytecodePatchContext.applyStage53Hooks(): String {
    var forumTabsHookCount = 0
    var forumAsMsgHookCount = 0
    var chGiftHookCount = 0
    var chSuggestHookCount = 0
    var chSearchHookCount = 0
    var chMuteHookCount = 0
    var blockedHookCount = 0
    var blockedChatFieldName = ""
    var blockedPeersFieldName = ""
    var blockedFromChatIdMethodName = ""

    var chatTypeDesc = ""
    var chatActivityClsDef: ClassDef? = null
    var updateBottomOverlayMName = ""

    // A. Forum View Mode: ChatObject.isForumTabs(TLRPC$Chat)Z + view_forum_as_messages reads
    classDefForEach { clsDef ->
        if (clsDef.type.startsWith("Ldev/vortexnode/")) return@classDefForEach
        for (m in clsDef.methods) {
            val insns = m.implementation?.instructions?.toList() ?: continue

            // A1. ChatObject.isForumTabs(TLRPC$Chat)Z
            if ((m.accessFlags and 0x8) != 0 &&
                m.parameters.size == 1 &&
                m.returnType == "Z" &&
                insns.any {
                    val fr = (it as? ReferenceInstruction)?.reference as? FieldReference
                    fr != null && fr.name == "forum_tabs" && fr.type == "Z"
                }
            ) {
                val mutCls = mutableClassDefBy(clsDef)
                val mutM = mutCls.methods.firstOrNull {
                    it.name == m.name && it.parameters.size == 1 && it.returnType == "Z" &&
                        it.parameters[0].type == m.parameters[0].type
                }
                val impl = mutM?.implementation
                if (impl != null && impl.registerCount >= 2) {
                    val p0Reg = impl.registerCount - 1
                    if (p0Reg in 1..15) {
                        mutM.addInstructions(
                            0,
                            """
                            invoke-static {v$p0Reg}, $STAGE53_HOOKS_CLASS->resolveForumTabsEarly(Ljava/lang/Object;)I
                            move-result v0
                            if-ltz v0, :vg_forum_tabs_stock
                            return v0
                            :vg_forum_tabs_stock
                            """.trimIndent(),
                        )
                        forumTabsHookCount++
                    }
                }
            }

            // A2. DialogsActivity / TopicsFragment: iget-boolean vX, vY, ...->view_forum_as_messages:Z
            val vfIndices = mutableListOf<Pair<Int, Int>>()
            for ((idx, insn) in insns.withIndex()) {
                if (insn.opcode == Opcode.IGET_BOOLEAN) {
                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (fr != null && fr.name == "view_forum_as_messages" && fr.type == "Z") {
                        val regA = (insn as TwoRegisterInstruction).registerA
                        if (regA < 16) vfIndices.add(idx to regA)
                    }
                }
            }
            if (vfIndices.isNotEmpty()) {
                val mutCls = mutableClassDefBy(clsDef)
                val mutM = mutCls.methods.firstOrNull {
                    it.name == m.name && it.returnType == m.returnType &&
                        it.parameters.map { p -> p.type } == m.parameters.map { p -> p.type }
                }
                if (mutM?.implementation != null) {
                    for ((idx, regA) in vfIndices.asReversed()) {
                        mutM.addInstructions(
                            idx + 1,
                            """
                            invoke-static {v$regA}, $STAGE53_HOOKS_CLASS->resolveViewForumAsMessages(Z)Z
                            move-result v$regA
                            """.trimIndent(),
                        )
                        forumAsMsgHookCount++
                    }
                }
            }

            // B. Locate ChatActivity.updateBottomOverlay(Z)V
            if (chatActivityClsDef == null &&
                m.parameters.size == 1 &&
                m.parameters[0].type == "Z" &&
                m.returnType == "V"
            ) {
                var hasGift = false
                var hasSuggest = false
                var hasMutedStr = false
                var foundChatType = ""
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (ref is FieldReference) {
                        if (ref.name == "stargifts_available" && ref.type == "Z") hasGift = true
                        if (ref.name == "broadcast_messages_allowed" && ref.type == "Z") {
                            hasSuggest = true
                            foundChatType = ref.definingClass
                        }
                    } else if (ref is StringReference && ref.string == "_muted") {
                        hasMutedStr = true
                    }
                }
                if (hasGift && hasSuggest && hasMutedStr) {
                    chatActivityClsDef = clsDef
                    updateBottomOverlayMName = m.name
                    chatTypeDesc = foundChatType
                }
            }

            // C. Locate MessageObject.getFromChatId()J
            if (blockedFromChatIdMethodName.isEmpty() &&
                (m.accessFlags and 0x8) == 0 &&
                m.parameters.isEmpty() &&
                m.returnType == "J" &&
                insns.size <= 12 &&
                clsDef.fields.any { it.type == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" }
            ) {
                var readsFromId = false
                var callsStaticPeerLong = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference
                    if (ref is FieldReference &&
                        ref.definingClass == "Lorg/telegram/tgnet/TLRPC${'$'}Message;" &&
                        ref.name == "from_id"
                    ) {
                        readsFromId = true
                    } else if (insn.opcode == Opcode.INVOKE_STATIC && ref is MethodReference &&
                        ref.definingClass == clsDef.type &&
                        ref.parameterTypes.size == 1 &&
                        ref.returnType == "J"
                    ) {
                        callsStaticPeerLong = true
                    }
                }
                if (readsFromId && callsStaticPeerLong) {
                    blockedFromChatIdMethodName = m.name
                }
            }
        }
    }

    // B2. Patch ChatActivity.updateBottomOverlay(Z)V (Gift, Suggest, Mute protection)
    val caDef = chatActivityClsDef
    if (caDef != null && updateBottomOverlayMName.isNotEmpty()) {
        val mutCa = mutableClassDefBy(caDef)
        val fdM = mutCa.methods.firstOrNull {
            it.name == updateBottomOverlayMName &&
                it.parameters.size == 1 &&
                it.parameters[0].type == "Z" &&
                it.returnType == "V"
        }
        val fdImpl = fdM?.implementation
        if (fdM != null && fdImpl != null) {
            val insns = fdImpl.instructions.toList()
            val edits = mutableListOf<Pair<Int, String>>()

            for (insn in insns) {
                val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                if (fr != null && fr.definingClass == caDef.type && fr.type == chatTypeDesc) {
                    blockedChatFieldName = fr.name
                    break
                }
            }

            var bottomBtnField: FieldReference? = null
            for (i in 0 until minOf(12, insns.size - 1)) {
                if (insns[i].opcode == Opcode.IGET_OBJECT && insns[i + 1].opcode == Opcode.IF_EQZ) {
                    val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                    val regA = (insns[i] as TwoRegisterInstruction).registerA
                    if (fr != null && fr.definingClass == caDef.type && regA < 16) {
                        bottomBtnField = fr
                        edits.add(
                            (i + 2) to "invoke-static {v$regA}, $STAGE53_HOOKS_CLASS->resetChannelBottomButton(Landroid/view/View;)V",
                        )
                        break
                    }
                }
            }

            for ((idx, insn) in insns.withIndex()) {
                if (insn.opcode == Opcode.IGET_BOOLEAN) {
                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    val regA = (insn as TwoRegisterInstruction).registerA
                    if (fr != null && regA < 16) {
                        if (fr.name == "stargifts_available" && fr.type == "Z") {
                            edits.add(
                                (idx + 1) to """
                                invoke-static {v$regA}, $STAGE53_HOOKS_CLASS->filterChannelGiftButton(Z)Z
                                move-result v$regA
                                """.trimIndent(),
                            )
                            chGiftHookCount++
                        } else if (fr.name == "broadcast_messages_allowed" && fr.type == "Z") {
                            edits.add(
                                (idx + 1) to """
                                invoke-static {v$regA}, $STAGE53_HOOKS_CLASS->filterChannelSuggestButton(Z)Z
                                move-result v$regA
                                """.trimIndent(),
                            )
                            chSuggestHookCount++
                        }
                    }
                }
            }

            if (bottomBtnField != null) {
                val mutedStrIdx = insns.indexOfFirst {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "_muted"
                }
                if (mutedStrIdx >= 0) {
                    var branch1End = -1
                    for (i in mutedStrIdx until minOf(insns.size, mutedStrIdx + 30)) {
                        if (insns[i].opcode == Opcode.IGET_OBJECT) {
                            val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                            if (fr != null && fr.definingClass == bottomBtnField.definingClass && fr.name == bottomBtnField.name) {
                                val btnReg = (insns[i] as TwoRegisterInstruction).registerA
                                for (j in i + 1 until minOf(insns.size, i + 8)) {
                                    val mr = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                                    if (mr != null && mr.definingClass == "Landroid/view/View;" && mr.name == "setEnabled") {
                                        if (btnReg < 16) {
                                            edits.add(
                                                (j + 1) to "invoke-static {v$btnReg}, $STAGE53_HOOKS_CLASS->applyChannelMuteProtection(Landroid/view/View;)V",
                                            )
                                            chMuteHookCount++
                                            branch1End = j
                                        }
                                        break
                                    }
                                }
                                if (branch1End >= 0) break
                            }
                        }
                    }
                    if (branch1End >= 0 && chatTypeDesc.isNotEmpty()) {
                        var isMutedCallIdx = -1
                        for (i in branch1End + 1 until minOf(insns.size, branch1End + 25)) {
                            val mr = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                            if (mr != null &&
                                mr.returnType == "Z" &&
                                mr.parameterTypes.size == 3 &&
                                mr.parameterTypes[0].toString() == "J" &&
                                mr.parameterTypes[1].toString() == "J" &&
                                mr.parameterTypes[2].toString() == chatTypeDesc
                            ) {
                                isMutedCallIdx = i
                                break
                            }
                        }
                        if (isMutedCallIdx >= 0) {
                            var found2 = 0
                            for (i in isMutedCallIdx + 1 until minOf(insns.size, isMutedCallIdx + 35)) {
                                if (insns[i].opcode == Opcode.IGET_OBJECT) {
                                    val fr = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fr != null && fr.definingClass == bottomBtnField.definingClass && fr.name == bottomBtnField.name) {
                                        val btnReg = (insns[i] as TwoRegisterInstruction).registerA
                                        if (i + 1 < insns.size) {
                                            val mr = (insns[i + 1] as? ReferenceInstruction)?.reference as? MethodReference
                                            if (mr != null && mr.definingClass == "Landroid/view/View;" && mr.name == "setEnabled" && btnReg < 16) {
                                                edits.add(
                                                    (i + 2) to "invoke-static {v$btnReg}, $STAGE53_HOOKS_CLASS->applyChannelMuteProtection(Landroid/view/View;)V",
                                                )
                                                chMuteHookCount++
                                                found2++
                                                if (found2 >= 2) break
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Hide channel bottom bar Search button (index 0 in ChatActivityBottomBar.setButtonVisible(IZZ)V)
            // Hook the target setButtonVisible(IZZ)V method directly at entry so ALL call sites respect index == 0.
            var bottomBarSetVisTarget: Pair<String, String>? = null
            for (insn in insns) {
                if (insn.opcode == Opcode.INVOKE_VIRTUAL && insn is FiveRegisterInstruction) {
                    val mr = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (mr != null &&
                        mr.definingClass != caDef.type &&
                        mr.returnType == "V" &&
                        mr.parameterTypes.size == 3 &&
                        mr.parameterTypes[0].toString() == "I" &&
                        mr.parameterTypes[1].toString() == "Z" &&
                        mr.parameterTypes[2].toString() == "Z" &&
                        classDefByOrNull(mr.definingClass)?.methods?.any { bm ->
                            bm.name == "getContainer" && bm.returnType == "Landroid/widget/FrameLayout;"
                        } == true
                    ) {
                        bottomBarSetVisTarget = mr.definingClass to mr.name
                        break
                    }
                }
            }
            if (bottomBarSetVisTarget != null) {
                val (barType, barMethodName) = bottomBarSetVisTarget
                val mutBar = mutableClassDefBy(barType)
                val setVisM = mutBar.methods.firstOrNull { m ->
                    m.name == barMethodName &&
                        m.returnType == "V" &&
                        m.parameters.size == 3 &&
                        m.parameters[0].type == "I" &&
                        m.parameters[1].type == "Z" &&
                        m.parameters[2].type == "Z"
                }
                if (setVisM != null) {
                    setVisM.addInstructions(
                        0,
                        """
                        invoke-static/range {p1 .. p2}, $STAGE53_HOOKS_CLASS->filterChannelSearchButton(IZ)Z
                        move-result p2
                        """.trimIndent(),
                    )
                    chSearchHookCount++
                }
            }

            for ((idx, smali) in edits.sortedByDescending { it.first }) {
                fdM.addInstructions(idx, smali)
            }
        }

        // C2. Resolve MessagesController.blockedPeers field from ChatActivity
        for (m in mutCa.methods) {
            if (blockedPeersFieldName.isNotEmpty()) break
            val insns = m.implementation?.instructions?.toList() ?: continue
            for ((i, insn) in insns.withIndex()) {
                if (insn.opcode == Opcode.IGET_OBJECT) {
                    val fr = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (fr != null &&
                        fr.type == "Lorg/telegram/messenger/support/LongSparseIntArray;" &&
                        fr.definingClass != caDef.type
                    ) {
                        val hasIndexOfKey = (i + 1 until minOf(insns.size, i + 10)).any { j ->
                            val mr = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                            mr != null &&
                                mr.definingClass == "Lorg/telegram/messenger/support/LongSparseIntArray;" &&
                                mr.name == "indexOfKey"
                        }
                        if (hasIndexOfKey) {
                            blockedPeersFieldName = fr.name
                            break
                        }
                    }
                }
            }
        }

        // C3. Hook ChatActivity.processLoadedMessages([Ljava/lang/Object;)V & didReceivedNotification(II[Ljava/lang/Object;)V
        if (blockedChatFieldName.isNotEmpty() && blockedPeersFieldName.isNotEmpty() && blockedFromChatIdMethodName.isNotEmpty()) {
            val b6M = mutCa.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "[Ljava/lang/Object;" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any {
                        val fr = (it as? ReferenceInstruction)?.reference as? FieldReference
                        fr != null && fr.name == "classGuid"
                    } == true
            }
            if (b6M?.implementation != null) {
                val insns = b6M.implementation!!.instructions.toList()
                val first = insns.firstOrNull()
                val thisReg = if (first != null && (first.opcode == Opcode.MOVE_OBJECT_FROM16 || first.opcode == Opcode.MOVE_OBJECT)) {
                    (first as TwoRegisterInstruction).registerA
                } else {
                    -1
                }
                val castIdx = insns.indexOfFirst {
                    it.opcode == Opcode.CHECK_CAST &&
                        ((it as? ReferenceInstruction)?.reference as? TypeReference)?.type == "Ljava/util/ArrayList;"
                }
                if (thisReg in 0..15 && castIdx >= 0) {
                    val listReg = (insns[castIdx] as OneRegisterInstruction).registerA
                    if (listReg in 0..15) {
                        b6M.addInstructions(
                            castIdx + 1,
                            """
                            invoke-static {v$thisReg, v$listReg}, $STAGE53_HOOKS_CLASS->filterBlockedGroupMessages(Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/ArrayList;
                            move-result-object v$listReg
                            """.trimIndent(),
                        )
                        blockedHookCount++
                    }
                }
            }

            val drnM = mutCa.methods.firstOrNull { m ->
                m.name == "didReceivedNotification" &&
                    m.parameters.size == 3 &&
                    m.parameters[2].type == "[Ljava/lang/Object;"
            }
            if (drnM?.implementation != null) {
                val insns = drnM.implementation!!.instructions.toList()
                val first = insns.firstOrNull()
                val thisReg = if (first != null && (first.opcode == Opcode.MOVE_OBJECT_FROM16 || first.opcode == Opcode.MOVE_OBJECT)) {
                    (first as TwoRegisterInstruction).registerA
                } else {
                    -1
                }
                if (thisReg in 0..15) {
                    for ((idx, insn) in insns.withIndex()) {
                        if (insn.opcode == Opcode.CHECK_CAST &&
                            ((insn as? ReferenceInstruction)?.reference as? TypeReference)?.type == "Ljava/util/ArrayList;"
                        ) {
                            val precededByLongVal = (maxOf(0, idx - 6) until idx).any { j ->
                                val mr = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                                mr != null && mr.definingClass == "Ljava/lang/Long;" && mr.name == "longValue"
                            }
                            if (precededByLongVal) {
                                val listReg = (insn as OneRegisterInstruction).registerA
                                if (listReg in 0..15) {
                                    drnM.addInstructions(
                                        idx + 1,
                                        """
                                        invoke-static {v$thisReg, v$listReg}, $STAGE53_HOOKS_CLASS->filterBlockedGroupMessages(Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/ArrayList;
                                        move-result-object v$listReg
                                        """.trimIndent(),
                                    )
                                    blockedHookCount++
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // D. Stage 5.3 Final: Fast Upload 4x (FileUploadOperation: 512 KB chunks x 8 parallel connections)
    var fastUploadHookCount = 0
    classDefForEach { clsDef ->
        if (fastUploadHookCount > 0) return@classDefForEach
        if (clsDef.type.startsWith("Ldev/vortexnode/")) return@classDefForEach
        val hasUploadInfo = clsDef.methods.any { m ->
            m.parameters.isEmpty() && m.returnType == "V" &&
                m.implementation?.instructions?.any {
                    ((it as? ReferenceInstruction)?.reference as? StringReference)?.string == "uploadinfo"
                } == true
        }
        if (!hasUploadInfo) return@classDefForEach
        val startUploadM = clsDef.methods.firstOrNull { m ->
            if (m.parameters.isNotEmpty() || m.returnType != "V") return@firstOrNull false
            val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
            var has10Mb = false
            var has512Kb = false
            var has128Kb = false
            var has8192 = false
            var hasIputByte = false
            for (insn in insns) {
                if (insn is WideLiteralInstruction) {
                    when (insn.wideLiteral) {
                        0xa00000L -> has10Mb = true
                        0x200L -> has512Kb = true
                        0x80L -> has128Kb = true
                    }
                } else if (insn is NarrowLiteralInstruction && insn.narrowLiteral == 0x2000) {
                    has8192 = true
                } else if (insn.opcode == Opcode.IPUT_BYTE) {
                    hasIputByte = true
                }
            }
            has10Mb && has512Kb && has128Kb && has8192 && hasIputByte
        }
        if (startUploadM != null) {
            val mutCls = mutableClassDefBy(clsDef)
            val mutM = mutCls.methods.firstOrNull {
                it.name == startUploadM.name && it.parameters.isEmpty() && it.returnType == "V"
            }
            val insns = mutM?.implementation?.instructions?.toList()
            if (mutM != null && insns != null) {
                val upEdits = mutableListOf<Pair<Int, String>>()

                // D1. Boost 128 KB (0x80L) non-big upload chunk floor -> 512 KB (0x200L)
                for ((i, insn) in insns.withIndex()) {
                    if (insn is WideLiteralInstruction && insn.wideLiteral == 0x80L && insn is OneRegisterInstruction) {
                        val has512Before = (maxOf(0, i - 15) until i).any { j ->
                            (insns[j] as? WideLiteralInstruction)?.wideLiteral == 0x200L
                        }
                        if (has512Before) {
                            val r = insn.registerA
                            upEdits.add(
                                (i + 1) to """
                                invoke-static/range {v$r .. v${r + 1}}, $STAGE53_HOOKS_CLASS->resolveFastUploadChunkKb(J)J
                                move-result-wide v$r
                                """.trimIndent(),
                            )
                            fastUploadHookCount++
                            break
                        }
                    }
                }

                // D2. Boost parallel upload connections (4 -> 8) right before iput-byte
                for ((i, insn) in insns.withIndex()) {
                    if (insn.opcode == Opcode.IPUT_BYTE && insn is TwoRegisterInstruction) {
                        val has8Before = (maxOf(0, i - 10) until i).any { j ->
                            (insns[j] as? NarrowLiteralInstruction)?.narrowLiteral == 8
                        }
                        val has4Before = (maxOf(0, i - 6) until i).any { j ->
                            (insns[j] as? NarrowLiteralInstruction)?.narrowLiteral == 4
                        }
                        if (has8Before && has4Before) {
                            val r = insn.registerA
                            upEdits.add(
                                i to """
                                invoke-static/range {v$r .. v$r}, $STAGE53_HOOKS_CLASS->resolveFastUploadConnections(I)I
                                move-result v$r
                                """.trimIndent(),
                            )
                            fastUploadHookCount++
                            break
                        }
                    }
                }

                for ((idx, smali) in upEdits.sortedByDescending { it.first }) {
                    mutM.addInstructions(idx, smali)
                }
            }
        }
    }

    val stage53Summary = "forum=${forumTabsHookCount}+${forumAsMsgHookCount},ch=${chMuteHookCount}/${chGiftHookCount}/${chSuggestHookCount}/${chSearchHookCount},blocked=${blockedHookCount},up=${fastUploadHookCount}"
    return "$stage53Summary|$blockedChatFieldName|$blockedPeersFieldName|$blockedFromChatIdMethodName"
}
