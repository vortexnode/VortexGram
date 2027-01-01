package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val EXT_MSG_HOOKS_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramHooks;"
private const val MSG_MENU_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramMessageMenu;"

@Suppress("unused")
val extendedMessageActionsPatch = bytecodePatch(
    name = "Extended Message Actions",
    description = "Expanded message actions & sharing (toggles start OFF):\n• Message context menu: Copy part, Copy photo, Details (+ raw JSON), Repeat, Reply in PM\n• Local Bookmarks (per-chat & global) & Hide for Me (local delete with restore)\n• Quick Save to Saved Messages & Quick Share buttons on posts\n• Extended Share Menu with folder tabs, quick search & live caption editing\n• Per-chat 3-dots header menu integration (Bookmarks & Hide/Show pinned)",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        val HOOKS_CLASS = EXT_MSG_HOOKS_CLASS
        val appLoaderDef = findApplicationLoaderDef()
        val baseFragmentType = findBaseFragmentType()

        // 1. Mark patch as present in ApplicationLoader.onCreate()V
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $EXT_MSG_HOOKS_CLASS->markExtendedMessageActionsPatched()V",
        )

        // 2. ChatActivity context menu hooks (createMenu + processSelectedOption)
        var chatActivityType: String? = null
        var createMenuName: String? = null
        var processOptionName: String? = null
        var selectedObjectFieldName: String? = null
        var selectedObjectGroupFieldName: String? = null
        var selectedObjectGroupType: String? = null
        var messageObjectType: String? = null

        classDefForEach { cls ->
            if (chatActivityType != null) return@classDefForEach
            if (cls.superclass != baseFragmentType) return@classDefForEach
            val cm = cls.methods.firstOrNull { m ->
                m.returnType == "Z" &&
                    m.parameters.size == 8 &&
                    m.parameters[0].type == "Landroid/view/View;" &&
                    m.parameters[1].type == "Z" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "F" &&
                    m.parameters[4].type == "F" &&
                    m.parameters[5].type == "Z" &&
                    m.parameters[6].type == "Z" &&
                    m.parameters[7].type == "Z"
            } ?: return@classDefForEach
            val po = cls.methods.firstOrNull { m ->
                m.returnType == "V" &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "I" &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "canSelectTopics"
                    } == true &&
                    m.implementation?.instructions?.any { insn ->
                        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "onlySelect"
                    } == true
            } ?: return@classDefForEach

            chatActivityType = cls.type
            createMenuName = cm.name
            processOptionName = po.name

            // First IGET_OBJECT on ChatActivity in processSelectedOption is selectedObject (MessageObject)
            val firstIget = po.implementation?.instructions?.firstOrNull { insn ->
                insn.opcode == Opcode.IGET_OBJECT &&
                    ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.definingClass == cls.type
            }
            val fieldRef = (firstIget as? ReferenceInstruction)?.reference as? FieldReference
            if (fieldRef != null) {
                selectedObjectFieldName = fieldRef.name
                messageObjectType = fieldRef.type
                // Resolve selectedObjectGroup (GroupedMessages) right after iput-object selectedObject in createMenu
                val cmInsns = cm.implementation?.instructions?.toList()
                if (cmInsns != null) {
                    for (idx in cmInsns.indices) {
                        val insn = cmInsns[idx]
                        if (insn.opcode == Opcode.IPUT_OBJECT) {
                            val r1 = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            if (r1 != null && r1.definingClass == cls.type && r1.name == selectedObjectFieldName) {
                                for (k in idx + 1 until minOf(idx + 5, cmInsns.size)) {
                                    val insn2 = cmInsns[k]
                                    if (insn2.opcode == Opcode.IPUT_OBJECT) {
                                        val r2 = (insn2 as? ReferenceInstruction)?.reference as? FieldReference
                                        if (r2 != null && r2.definingClass == cls.type && r2.name != selectedObjectFieldName && r2.type != messageObjectType) {
                                            selectedObjectGroupFieldName = r2.name
                                            selectedObjectGroupType = r2.type
                                            break
                                        }
                                    }
                                }
                                if (selectedObjectGroupFieldName != null) break
                            }
                        }
                    }
                }
            }
        }

        if (chatActivityType != null && createMenuName != null && processOptionName != null) {
            // Resolve messageOwner field on MessageObject
            var messageOwnerFieldName: String? = null
            if (messageObjectType != null) {
                val msgObjDef = classDefByOrNull(messageObjectType!!)
                messageOwnerFieldName = msgObjDef?.fields?.firstOrNull {
                    it.type == "Lorg/telegram/tgnet/TLRPC\$Message;"
                }?.name
            }
            var menuGroupListFieldName: String? = null
            if (selectedObjectGroupType != null) {
                val grpDef = classDefByOrNull(selectedObjectGroupType!!)
                menuGroupListFieldName = grpDef?.fields?.firstOrNull {
                    it.type == "Ljava/util/ArrayList;"
                }?.name
            }

            val chatMut = mutableClassDefBy(chatActivityType!!)
            var createMenuHooked = false
            var processOptionHooked = false

            // Hook createMenu right AT options.isEmpty() using replaceInstruction + addInstructions(idx + 1)
            // so branch target label (:cond_7e7 from if-eqz p8) lands on our onCreateMenu call instead of skipping it!
            chatMut.methods.firstOrNull {
                it.name == createMenuName &&
                    it.parameters.size == 8 &&
                    it.returnType == "Z"
            }?.let { cmMut ->
                val impl = cmMut.implementation
                if (impl != null) {
                    val insns = impl.instructions.toList()
                    // Find the unique 3-ArrayList cluster: icons, items, options created within 20 instructions
                    var iconsReg = -1
                    var itemsReg = -1
                    var optionsReg = -1
                    var clusterEndIdx = -1
                    val arrayListCreates = mutableListOf<Pair<Int, Int>>()
                    for (idx in insns.indices) {
                        val insn = insns[idx]
                        if (insn.opcode == Opcode.NEW_INSTANCE) {
                            val tref = (insn as? ReferenceInstruction)?.reference as? TypeReference
                            if (tref?.type == "Ljava/util/ArrayList;") {
                                arrayListCreates.add(idx to (insn as OneRegisterInstruction).registerA)
                            }
                        }
                    }
                    for (k in 0..arrayListCreates.size - 3) {
                        val (i0, r0) = arrayListCreates[k]
                        val (i1, r1) = arrayListCreates[k + 1]
                        val (i2, r2) = arrayListCreates[k + 2]
                        if (i2 - i0 <= 20) {
                            iconsReg = r0
                            itemsReg = r1
                            optionsReg = r2
                            clusterEndIdx = i2
                            break
                        }
                    }

                    // Resolve 'this' register (p0 alias in low register from instruction 0)
                    val p0Reg = impl.registerCount - 9 // this + 8 params
                    var thisReg = if (p0Reg < 16) p0Reg else -1
                    if (thisReg < 0 && insns.isNotEmpty()) {
                        val first = insns[0]
                        if ((first.opcode == Opcode.MOVE_OBJECT_FROM16 || first.opcode == Opcode.MOVE_OBJECT) &&
                            (first as TwoRegisterInstruction).registerB == p0Reg &&
                            first.registerA < 16
                        ) {
                            thisReg = first.registerA
                        }
                    }

                    // Find the first options.isEmpty() after clusterEndIdx
                    var isEmptyIdx = -1
                    if (clusterEndIdx >= 0 && optionsReg >= 0) {
                        for (idx in (clusterEndIdx + 1) until insns.size) {
                            val insn = insns[idx]
                            if (insn.opcode == Opcode.INVOKE_VIRTUAL) {
                                val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                if (mref != null &&
                                    mref.definingClass == "Ljava/util/ArrayList;" &&
                                    mref.name == "isEmpty" &&
                                    mref.parameterTypes.isEmpty() &&
                                    mref.returnType == "Z" &&
                                    (insn as FiveRegisterInstruction).registerC == optionsReg
                                ) {
                                    isEmptyIdx = idx
                                    break
                                }
                            }
                        }
                    }

                    if (isEmptyIdx >= 0 &&
                        thisReg in 0..15 &&
                        itemsReg in 0..15 &&
                        optionsReg in 0..15 &&
                        iconsReg in 0..15
                    ) {
                        cmMut.replaceInstruction(
                            isEmptyIdx,
                            "invoke-static {v$thisReg, v$itemsReg, v$optionsReg, v$iconsReg}, $MSG_MENU_CLASS->onCreateMenu(Ljava/lang/Object;Ljava/util/ArrayList;Ljava/util/ArrayList;Ljava/util/ArrayList;)V",
                        )
                        cmMut.addInstructions(
                            isEmptyIdx + 1,
                            "invoke-virtual {v$optionsReg}, Ljava/util/ArrayList;->isEmpty()Z",
                        )
                        createMenuHooked = true
                    }
                }
            }

            // Hook processSelectedOption(I)V at index 0 using invoke-static/range (registers >= 16)
            chatMut.methods.firstOrNull {
                it.name == processOptionName &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "I" &&
                    it.returnType == "V"
            }?.let { poMut ->
                poMut.addInstructions(
                    0,
                    """
                    invoke-static/range {p0 .. p1}, $MSG_MENU_CLASS->onOptionSelected(Ljava/lang/Object;I)Z
                    move-result v0
                    if-eqz v0, :vg_mm_continue
                    return-void
                    :vg_mm_continue
                    """.trimIndent(),
                )
                processOptionHooked = true
            }

            // Hook ActionBarMenuSubItem.setTextAndIcon(CharSequence, int, Drawable)V so custom
            // sentinel icon IDs (0x7001 / 0x7002) render original Telegram-style vector drawables.
            // Note: R8 inlines the 2-arg (CharSequence, int) forwarder, so match purely on the
            // 3-arg non-static (CharSequence, int, Drawable)V signature without superclass/2-arg gates.
            var customIconHookCount = 0
            val customIconTargetTypes = mutableListOf<String>()
            val fallbackIconTargetTypes = mutableListOf<String>()
            classDefForEach { cls ->
                val m3 = cls.methods.firstOrNull { m ->
                    (m.accessFlags and 0x408) == 0 && // non-static, non-abstract
                        m.returnType == "V" &&
                        m.parameters.size == 3 &&
                        m.parameters[0].type == "Ljava/lang/CharSequence;" &&
                        m.parameters[1].type == "I" &&
                        m.parameters[2].type == "Landroid/graphics/drawable/Drawable;" &&
                        m.implementation != null
                } ?: return@classDefForEach
                val setsIconOrText = m3.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && (
                        ref.name == "setImageDrawable" ||
                            ref.name == "setImageResource" ||
                            ref.name == "setText"
                        )
                } == true
                if (setsIconOrText) {
                    customIconTargetTypes.add(cls.type)
                } else {
                    fallbackIconTargetTypes.add(cls.type)
                }
            }
            val iconTargetsToHook = if (customIconTargetTypes.isNotEmpty()) {
                customIconTargetTypes
            } else {
                fallbackIconTargetTypes
            }
            for (targetType in iconTargetsToHook) {
                val subMut = mutableClassDefBy(targetType)
                for (m3 in subMut.methods) {
                    if ((m3.accessFlags and 0x408) != 0) continue
                    if (m3.returnType != "V" ||
                        m3.parameters.size != 3 ||
                        m3.parameters[0].type != "Ljava/lang/CharSequence;" ||
                        m3.parameters[1].type != "I" ||
                        m3.parameters[2].type != "Landroid/graphics/drawable/Drawable;"
                    ) continue
                    val impl3 = m3.implementation ?: continue
                    val localRegs = impl3.registerCount - 4
                    val p0Idx = impl3.registerCount - 4
                    val p2Idx = impl3.registerCount - 2
                    val p3Idx = impl3.registerCount - 1
                    if (localRegs >= 2 && p0Idx < 256 && p2Idx < 256 && p3Idx < 256) {
                        m3.addInstructions(
                            0,
                            """
                            if-nez p3, :vg_custom_icon_done
                            move-object/from16 v0, p0
                            move/from16 v1, p2
                            invoke-static {v0, v1}, $MSG_MENU_CLASS->resolveCustomIcon(Ljava/lang/Object;I)Landroid/graphics/drawable/Drawable;
                            move-result-object v0
                            if-eqz v0, :vg_custom_icon_done
                            move-object/16 p3, v0
                            const/16 p2, 0x0
                            :vg_custom_icon_done
                            nop
                            """.trimIndent(),
                        )
                        customIconHookCount++
                    }
                }
            }

            // Resolve ChatActivity.showFieldPanelForReply(MessageObject)V (1-arg wrapper calling 12-arg showFieldPanel)
            var replyPanelMethodName: String? = null
            if (messageObjectType != null) {
                replyPanelMethodName = chatMut.methods.firstOrNull { m ->
                    (m.accessFlags and 0x408) == 0 &&
                        m.returnType == "V" &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == messageObjectType &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null &&
                                ref.definingClass == chatActivityType &&
                                ref.parameterTypes.size == 12 &&
                                ref.parameterTypes[0] == "Z" &&
                                ref.parameterTypes[1] == messageObjectType &&
                                ref.returnType == "V"
                        } == true
                }?.name
            }

            // Resolve ChatActivity.forwardMessages(ArrayList, Z, Z, Z, I, J)V (handles currentDialogId + forum topicId natively)
            val forwardSelfMethodName = chatMut.methods.firstOrNull { m ->
                (m.accessFlags and 0x408) == 0 &&
                    m.returnType == "V" &&
                    m.parameters.size == 6 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type == "Z" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "Z" &&
                    m.parameters[4].type == "I" &&
                    m.parameters[5].type == "J"
            }?.name

            // Resolve ChatActivity.scrollToMessageId(IIZIZI)V
            val scrollToMsgMethodName = chatMut.methods.firstOrNull { m ->
                (m.accessFlags and 0x408) == 0 &&
                    m.returnType == "V" &&
                    m.parameters.size == 6 &&
                    m.parameters[0].type == "I" &&
                    m.parameters[1].type == "I" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "I" &&
                    m.parameters[4].type == "Z" &&
                    m.parameters[5].type == "I"
            }?.name

            // Hook ChatActivity.createView(Context)View for 3-dots header menu ("Bookmarks")
            // and its ActionBarMenuOnItemClick handler class.
            var headerItemFieldName: String? = null
            var addSubItemMethodName: String? = null
            var subItemWrapperType: String? = null
            var headerCreateHooked = false
            var headerClickHooked = false
            var headerClickClassType: String? = null

            chatMut.methods.firstOrNull { m ->
                m.name == "createView" &&
                    m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/content/Context;" &&
                    m.returnType == "Landroid/view/View;"
            }?.let { cvMut ->
                val cvImpl = cvMut.implementation
                if (cvImpl != null) {
                    val insns = cvImpl.instructions.toList()
                    // 1) Find headerItem field & addSubItem(IILjava/lang/String;) via msg_clear (0x7f080570)
                    // or fallback to first invoke-virtual (IILjava/lang/String;) on a ChatActivity field
                    for (idx in insns.indices) {
                        val insn = insns[idx]
                        if (insn.opcode == Opcode.INVOKE_VIRTUAL) {
                            val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            if (mref != null &&
                                mref.parameterTypes.size == 3 &&
                                mref.parameterTypes[0] == "I" &&
                                mref.parameterTypes[1] == "I" &&
                                mref.parameterTypes[2] == "Ljava/lang/String;" &&
                                mref.returnType.startsWith("L")
                            ) {
                                // Check backwards within 20 insns for iget-object on chatActivityType
                                val targetObjReg = (insn as FiveRegisterInstruction).registerC
                                for (k in idx - 1 downTo maxOf(0, idx - 25)) {
                                    val prev = insns[k]
                                    if (prev.opcode == Opcode.IGET_OBJECT) {
                                        val fref = (prev as? ReferenceInstruction)?.reference as? FieldReference
                                        if (fref != null &&
                                            fref.definingClass == chatActivityType &&
                                            fref.type == mref.definingClass &&
                                            (prev as TwoRegisterInstruction).registerA == targetObjReg
                                        ) {
                                            headerItemFieldName = fref.name
                                            addSubItemMethodName = mref.name
                                            subItemWrapperType = mref.returnType
                                            break
                                        }
                                    }
                                }
                                if (headerItemFieldName != null) break
                            }
                        }
                    }

                    // 2) Find ActionBarMenuOnItemClick concrete subclass passed to setActionBarMenuOnItemClick
                    for (idx in insns.indices) {
                        val insn = insns[idx]
                        if (insn.opcode == Opcode.INVOKE_VIRTUAL) {
                            val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            if (mref != null && mref.name == "setActionBarMenuOnItemClick" && mref.parameterTypes.size == 1) {
                                val argReg = (insn as FiveRegisterInstruction).registerD
                                for (k in idx - 1 downTo maxOf(0, idx - 8)) {
                                    val prev = insns[k]
                                    if (prev.opcode == Opcode.NEW_INSTANCE &&
                                        (prev as OneRegisterInstruction).registerA == argReg
                                    ) {
                                        val tref = (prev as? ReferenceInstruction)?.reference as? TypeReference
                                        if (tref != null) {
                                            headerClickClassType = tref.type
                                            break
                                        }
                                    }
                                }
                                if (headerClickClassType != null) break
                            }
                        }
                    }

                    // 3) Inject VortexGramMessageMenu.onCreateChatHeaderMenu(this) right before return-object
                    if (headerItemFieldName != null && addSubItemMethodName != null) {
                        for (idx in insns.indices.reversed()) {
                            if (insns[idx].opcode == Opcode.RETURN_OBJECT) {
                                // Check preceding iget-object for this register (v1 in 13.5.0)
                                var thisReg = -1
                                if (idx > 0 && insns[idx - 1].opcode == Opcode.IGET_OBJECT) {
                                    val prev = insns[idx - 1] as TwoRegisterInstruction
                                    val fref = (prev as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fref != null && fref.name == "fragmentView") {
                                        thisReg = prev.registerB
                                    }
                                }
                                if (thisReg in 0..15) {
                                    cvMut.addInstructions(
                                        idx,
                                        "invoke-static {v$thisReg}, $MSG_MENU_CLASS->onCreateChatHeaderMenu(Ljava/lang/Object;)V",
                                    )
                                    headerCreateHooked = true
                                }
                                break
                            }
                        }
                    }
                }
            }

            // 4) Hook onItemClick(I)V on ChatActivity's ActionBarMenuOnItemClick subclass
            if (headerClickClassType != null) {
                val hcMut = mutableClassDefBy(headerClickClassType!!)
                hcMut.methods.firstOrNull { m ->
                    (m.accessFlags and 0x408) == 0 &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "I" &&
                        m.returnType == "V"
                }?.let { clickMut ->
                    clickMut.addInstructions(
                        0,
                        """
                        invoke-static/range {p0 .. p1}, $MSG_MENU_CLASS->onHeaderMenuItemClick(Ljava/lang/Object;I)Z
                        move-result v0
                        if-eqz v0, :vg_hm_continue
                        return-void
                        :vg_hm_continue
                        """.trimIndent(),
                    )
                    headerClickHooked = true
                }
            }

            // 5) Stage 3 (Hide for Me): resolve ChatActivity.removeMessages(ArrayList, J, Z, Z)V
            //    and hook ChatActivity.didReceivedNotification(II[Ljava/lang/Object;)V to filter locally hidden messages.
            val removeMsgsMethodName = chatMut.methods.firstOrNull { m ->
                (m.accessFlags and 0x408) == 0 &&
                    m.returnType == "V" &&
                    m.parameters.size == 4 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type == "J" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "Z"
            }?.name

            var notifCenterType: String? = null
            var messagesDidLoadFieldName: String? = null
            var didReceiveHooked = false
            chatMut.methods.firstOrNull { m ->
                m.name == "didReceivedNotification" &&
                    m.parameters.size == 3 &&
                    m.parameters[0].type == "I" &&
                    m.parameters[1].type == "I" &&
                    m.parameters[2].type == "[Ljava/lang/Object;" &&
                    m.returnType == "V"
            }?.let { drnMut ->
                val drnInsns = drnMut.implementation?.instructions?.toList()
                if (drnInsns != null) {
                    for (idx in drnInsns.indices) {
                        val insn = drnInsns[idx]
                        if (insn.opcode == Opcode.SGET) {
                            val fref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            if (fref != null && fref.type == "I") {
                                var callsSingleObjArr = false
                                for (k in (idx + 1) until minOf(drnInsns.size, idx + 8)) {
                                    if (drnInsns[k].opcode == Opcode.INVOKE_VIRTUAL) {
                                        val mref = (drnInsns[k] as? ReferenceInstruction)?.reference as? MethodReference
                                        if (mref != null &&
                                            mref.definingClass == chatActivityType &&
                                            mref.parameterTypes.size == 1 &&
                                            mref.parameterTypes[0] == "[Ljava/lang/Object;" &&
                                            mref.returnType == "V"
                                        ) {
                                            callsSingleObjArr = true
                                            break
                                        }
                                    }
                                }
                                if (callsSingleObjArr) {
                                    notifCenterType = fref.definingClass
                                    messagesDidLoadFieldName = fref.name
                                    break
                                }
                            }
                        }
                    }
                    drnMut.addInstructions(
                        0,
                        "invoke-static/range {p0 .. p3}, $MSG_MENU_CLASS->onChatDidReceivedNotification(Ljava/lang/Object;II[Ljava/lang/Object;)V",
                    )
                    didReceiveHooked = true
                }
            }

            val chatActJavaName = chatActivityType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
            val selField = selectedObjectFieldName ?: ""
            val ownField = messageOwnerFieldName ?: ""
            val cmFlag = if (createMenuHooked) 1 else 0
            val poFlag = if (processOptionHooked) 1 else 0
            val grpField = selectedObjectGroupFieldName ?: ""
            val grpListField = menuGroupListFieldName ?: ""
            val rpMethod = replyPanelMethodName ?: ""
            val fwdMethod = forwardSelfMethodName ?: ""
            val hdrField = headerItemFieldName ?: ""
            val hdrAddMethod = addSubItemMethodName ?: ""
            val scrMethod = scrollToMsgMethodName ?: ""
            val hdrHooks = (if (headerCreateHooked) 1 else 0) + (if (headerClickHooked) 1 else 0)
            val rmMethod = removeMsgsMethodName ?: ""
            val ncJavaName = notifCenterType?.removePrefix("L")?.removeSuffix(";")?.replace('/', '.') ?: ""
            val mdlField = messagesDidLoadFieldName ?: ""
            val drnFlag = if (didReceiveHooked) 1 else 0
            var subItemSetTextMethod = ""
            var subItemSetIconMethod = ""
            var subItemSetVisMethod = ""
            val subWrapType = subItemWrapperType
            if (subWrapType != null && subWrapType.startsWith("L")) {
                classDefForEach { cls ->
                    if (cls.type != subWrapType) return@classDefForEach
                    for (m in cls.methods) {
                        if (subItemSetTextMethod.isEmpty() &&
                            m.parameters.size == 1 &&
                            m.parameters[0].type == "Ljava/lang/CharSequence;" &&
                            m.returnType == "V"
                        ) {
                            subItemSetTextMethod = m.name
                        } else if (m.parameters.size == 1 &&
                            m.parameters[0].type == "I" &&
                            m.returnType == "V"
                        ) {
                            val callsSetIcon = m.implementation?.instructions?.any { insn ->
                                val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                mref != null && mref.name == "setIcon" &&
                                    mref.parameterTypes.size == 1 && mref.parameterTypes[0] == "I"
                            } == true
                            if (subItemSetIconMethod.isEmpty() && callsSetIcon) {
                                subItemSetIconMethod = m.name
                            }
                            val callsSetVis = m.implementation?.instructions?.any { insn ->
                                val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                mref != null && mref.name == "setVisibility" &&
                                    mref.parameterTypes.size == 1 && mref.parameterTypes[0] == "I"
                            } == true
                            if (subItemSetVisMethod.isEmpty() && callsSetVis) {
                                subItemSetVisMethod = m.name
                            }
                        }
                    }
                }
            }
            val packedMenuBridge = "$selField|$ownField|$cmFlag|$poFlag|$grpField|$grpListField|$customIconHookCount|$chatActJavaName|$rpMethod|$fwdMethod|$hdrField|$hdrAddMethod|$scrMethod|$hdrHooks|$rmMethod|$ncJavaName|$mdlField|$drnFlag|$subItemSetTextMethod|$subItemSetIconMethod|$subItemSetVisMethod"
            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedMenuBridge"
                invoke-static {v0}, $MSG_MENU_CLASS->registerBridge(Ljava/lang/String;)V
                """.trimIndent(),
            )
        }

        // 33. Chats: Quick Save to Saved Messages ("cloud" button above Share button on posts)
        var chatCellType: String? = null
        var groupMsgsType: String? = null
        var cellAccountFieldName: String? = null
        var shareXFieldName: String? = null
        var shareYFieldName: String? = null
        var cellPaintMethodName: String? = null
        classDefForEach { cls ->
            if (chatCellType != null) return@classDefForEach
            val hasGetMsg = cls.methods.any { it.name == "getMessageObject" && it.parameters.isEmpty() }
            if (!hasGetMsg) return@classDefForEach
            val grpM = cls.methods.firstOrNull { it.name == "getCurrentMessagesGroup" && it.parameters.isEmpty() }
                ?: return@classDefForEach
            val hasShareIcon = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is StringReference && ref.string == "drawableShareIcon"
                } == true
            }
            if (hasShareIcon) {
                chatCellType = cls.type
                groupMsgsType = grpM.returnType
            }
        }

        var sendHelperType: String? = null
        var sendHelperGetInstName: String? = null
        var sendHelperFwdName: String? = null
        var userCfgGetIdName: String? = null
        classDefForEach { cls ->
            if (sendHelperType != null) return@classDefForEach
            val fwdM = cls.methods.firstOrNull { m ->
                m.parameters.size == 12 &&
                    m.parameters[0].type == "Ljava/util/ArrayList;" &&
                    m.parameters[1].type == "J" &&
                    m.parameters[2].type == "Z" &&
                    m.parameters[3].type == "Z" &&
                    m.parameters[4].type == "Z" &&
                    m.returnType == "I"
            } ?: return@classDefForEach
            val getInstM = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "I" &&
                    m.returnType == cls.type
            } ?: return@classDefForEach
            val fwdInsns = fwdM.implementation?.instructions?.toList() ?: return@classDefForEach
            var uidMethod: String? = null
            for (k in fwdInsns.indices) {
                val ref = (fwdInsns[k] as? ReferenceInstruction)?.reference
                if (ref is MethodReference && ref.name == "getUserConfig" && ref.parameterTypes.isEmpty()) {
                    for (j in k + 1 until minOf(k + 6, fwdInsns.size)) {
                        val ref2 = (fwdInsns[j] as? ReferenceInstruction)?.reference
                        if (ref2 is MethodReference && ref2.parameterTypes.isEmpty() && ref2.returnType == "J") {
                            uidMethod = ref2.name
                            break
                        }
                    }
                    if (uidMethod != null) break
                }
            }
            if (uidMethod != null) {
                sendHelperType = cls.type
                sendHelperGetInstName = getInstM.name
                sendHelperFwdName = fwdM.name
                userCfgGetIdName = uidMethod
            }
        }

        // Resolve BulletinFactory (Saved Messages + emoji tag picker banner)
        var bulletinFactoryType: String? = null
        var bulletinOfName: String? = null
        var bulletinShowSavedName: String? = null
        classDefForEach { cls ->
            if (bulletinFactoryType != null) return@classDefForEach
            val hasTagStr = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is StringReference && ref.string == "SavedTagMessagesTagged"
                } == true
            }
            if (!hasTagStr) return@classDefForEach
            val ofM = cls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == baseFragmentType &&
                    m.returnType == cls.type
            }
            val showSavedM = cls.methods.firstOrNull { m ->
                m.parameters.size == 2 &&
                    m.parameters[0].type == "I" &&
                    m.parameters[1].type == "J" &&
                    m.returnType == "Z"
            }
            if (ofM != null && showSavedM != null) {
                bulletinFactoryType = cls.type
                bulletinOfName = ofM.name
                bulletinShowSavedName = showSavedM.name
            }
        }

        // Resolve LaunchActivity.getSafeLastFragment() (static ()Lorg/telegram/ui/ActionBar/e;)
        var launchGetFragName: String? = null
        val qsLaunchDef = classDefByOrNull("Lorg/telegram/ui/LaunchActivity;")
        if (qsLaunchDef != null) {
            for (m in qsLaunchDef.methods) {
                if (m.parameters.isEmpty() && m.returnType == baseFragmentType) {
                    val hasSafe = m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.name == "getSafeLastFragment"
                    } == true
                    if (hasSafe) {
                        launchGetFragName = m.name
                        break
                    }
                }
            }
        }

        var groupMsgsFieldName: String? = null
        if (groupMsgsType != null) {
            val gDef = classDefByOrNull(groupMsgsType!!)
            groupMsgsFieldName = gDef?.fields?.firstOrNull { it.type == "Ljava/util/ArrayList;" }?.name
        }

        if (chatCellType != null && sendHelperType != null && sendHelperGetInstName != null &&
            sendHelperFwdName != null && userCfgGetIdName != null
        ) {
            val ccCls = mutableClassDefBy(chatCellType!!)
            cellPaintMethodName = ccCls.methods.firstOrNull {
                it.parameters.size == 1 &&
                    it.parameters[0].type == "Ljava/lang/String;" &&
                    it.returnType == "Landroid/graphics/Paint;"
            }?.name

            for (m in ccCls.methods) {
                if (cellAccountFieldName != null) break
                val insns = m.implementation?.instructions?.toList() ?: continue
                for (k in 0 until insns.size - 1) {
                    val r1 = (insns[k] as? ReferenceInstruction)?.reference
                    val r2 = (insns[k + 1] as? ReferenceInstruction)?.reference
                    if (r1 is FieldReference && r1.definingClass == chatCellType && r1.type == "I" &&
                        r2 is MethodReference && r2.definingClass == sendHelperType && r2.name == sendHelperGetInstName
                    ) {
                        cellAccountFieldName = r1.name
                        break
                    }
                }
            }

            var drawShareByteField: String? = null
            // Hook right before "drawableShareIcon" in ChatMessageCell.drawShareButton (w1)
            for (m in ccCls.methods) {
                val insns = m.implementation?.instructions?.toList() ?: continue
                var shareIconIdx = -1
                for (j in insns.indices) {
                    val rj = (insns[j] as? ReferenceInstruction)?.reference
                    if (rj is StringReference && rj.string == "drawableShareIcon") {
                        shareIconIdx = j
                        break
                    }
                }
                if (shareIconIdx < 0) continue

                var drawableReg = -1
                var canvasReg = -1
                var drawIdx = -1
                // Find float fields l9 (shareX) and m9 (shareY) + Drawable.draw(Canvas) right after setBounds
                val floatFields = mutableListOf<String>()
                for (k in shareIconIdx + 1 until minOf(shareIconIdx + 35, insns.size)) {
                    val rk = (insns[k] as? ReferenceInstruction)?.reference
                    if (rk is FieldReference && rk.definingClass == chatCellType && rk.type == "F") {
                        if (!floatFields.contains(rk.name)) floatFields.add(rk.name)
                    }
                    if (rk is MethodReference &&
                        rk.definingClass == "Landroid/graphics/drawable/Drawable;" &&
                        rk.name == "draw" &&
                        rk.parameterTypes == listOf("Landroid/graphics/Canvas;")
                    ) {
                        val fiDraw = insns[k] as? FiveRegisterInstruction
                        if (fiDraw != null) {
                            drawableReg = fiDraw.registerC
                            canvasReg = fiDraw.registerD
                        }
                        drawIdx = k
                        break
                    }
                }
                if (floatFields.size >= 2) {
                    shareXFieldName = floatFields[0]
                    shareYFieldName = floatFields[1]
                }
                // Telegram 13.5.0 compactMode ("Without bubbles"): align Quick Share/Save column
                // strictly to getCompactRight() - dp(32f) instead of Math.min(bubbleRight, compactRight)
                // so narrow media/channel posts never leave buttons floating mid-screen.
                // Uses replaceInstruction only (zero index shift).
                for (ci in insns.indices) {
                    val cr = (insns[ci] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (cr.definingClass == chatCellType && cr.name == "getCompactRight" && cr.parameterTypes.isEmpty()) {
                        if (ci + 1 >= insns.size || insns[ci + 1].opcode != Opcode.MOVE_RESULT) continue
                        val compactReg = (insns[ci + 1] as? OneRegisterInstruction)?.registerA ?: continue
                        if (compactReg !in 0..15) continue
                        for (mi in (ci + 2) until minOf(ci + 24, insns.size - 1)) {
                            val mr = (insns[mi] as? ReferenceInstruction)?.reference
                            if (insns[mi].opcode == Opcode.IPUT && mr is FieldReference && mr.definingClass == chatCellType && mr.name == shareXFieldName) {
                                break
                            }
                            if (mr is MethodReference && mr.definingClass == "Ljava/lang/Math;" && mr.name == "min" && mr.parameterTypes == listOf("F", "F")) {
                                if (insns[mi + 1].opcode == Opcode.MOVE_RESULT) {
                                    val destReg = (insns[mi + 1] as? OneRegisterInstruction)?.registerA ?: continue
                                    if (destReg in 0..15) {
                                        if (destReg == compactReg) {
                                            m.replaceInstruction(mi, "nop")
                                        } else {
                                            m.replaceInstruction(mi, "move v$destReg, v$compactReg")
                                        }
                                        m.replaceInstruction(mi + 1, "nop")
                                    }
                                }
                            }
                        }
                    }
                }
                // Replace native Drawable.draw(Canvas) with our Smart Action Button renderer.
                // Uses p0..p1 (v0 is overwritten by float m9 right before Drawable.draw) and
                // dead scratch reg v2 (only read by qd0.r right before drawIdx, then method returns).
                if (drawIdx > shareIconIdx && drawableReg in 0..15 && canvasReg in 0..15) {
                    val scratchReg = if (drawableReg != 2 && canvasReg != 2) 2 else if (drawableReg != 3 && canvasReg != 3) 3 else 0
                    m.replaceInstruction(
                        drawIdx,
                        "invoke-static/range {p0 .. p1}, $HOOKS_CLASS->drawSmartActionButton(Landroid/view/View;Landroid/graphics/Canvas;)Z",
                    )
                    m.addInstructions(
                        drawIdx + 1,
                        """
                        move-result v$scratchReg
                        if-nez v$scratchReg, :vg_skip_native_share
                        invoke-virtual {v$drawableReg, v$canvasReg}, Landroid/graphics/drawable/Drawable;->draw(Landroid/graphics/Canvas;)V
                        :vg_skip_native_share
                        nop
                        """.trimIndent(),
                    )
                }
                // Clamp outgoing wide-album shareX >= 6dp right after all l9 writes converge (after a9=true, before :cond_204 reads l9)
                // Runs AFTER drawIdx edit above (lower index -> zero shift of drawIdx).
                if (shareXFieldName != null && shareIconIdx > 30) {
                    var clampIdx = -1
                    for (ki in (shareIconIdx - 1) downTo 10) {
                        val rk = (insns[ki] as? ReferenceInstruction)?.reference
                        if (insns[ki].opcode == Opcode.IPUT_BOOLEAN &&
                            rk is FieldReference &&
                            rk.definingClass == chatCellType &&
                            rk.type == "Z" &&
                            insns[ki - 1].opcode == Opcode.CONST_4
                        ) {
                            // Verify the next l9 read happens within 20 instructions after ki
                            val hasSoonL9Read = (ki + 1 until minOf(shareIconIdx, ki + 22)).any { ni ->
                                val rn = (insns[ni] as? ReferenceInstruction)?.reference
                                insns[ni].opcode == Opcode.IGET &&
                                    rn is FieldReference &&
                                    rn.definingClass == chatCellType &&
                                    rn.name == shareXFieldName
                            }
                            if (hasSoonL9Read) {
                                clampIdx = ki + 1
                                break
                            }
                        }
                    }
                    if (clampIdx > 0) {
                        m.addInstructions(
                            clampIdx,
                            "invoke-static/range {p0 .. p0}, $HOOKS_CLASS->clampSmartShareX(Landroid/view/View;)V",
                        )
                    }
                }
                // Structural resolution for Quick Share button (ChatMessageCell.drawShareButton byte field)
                for (k in 0 until minOf(25, insns.size)) {
                    val rk = (insns[k] as? ReferenceInstruction)?.reference
                    if (insns[k].opcode == Opcode.IGET_BYTE && rk is FieldReference && rk.definingClass == chatCellType && rk.type == "B") {
                        drawShareByteField = rk.name
                        break
                    }
                }
                val targetDrawShareField = drawShareByteField
                if (targetDrawShareField != null) {
                    // Telegram 13.5.0 compactMode ("Without bubbles"): native 40dp Safe-Zone on ALL
                    // incoming messages (DMs, groups, channels) whenever drawShareButton != 0,
                    // bypassing the channel-only MessageObject.isChannel() gate inside getCompactSideButtonColumn().
                    for (cm in ccCls.methods) {
                        if (cm.name != "getCompactSideButtonColumn" || cm.parameterTypes.isNotEmpty() || cm.returnType != "I") continue
                        val cInsns = cm.implementation?.instructions?.toList() ?: continue
                        if (cInsns.size < 10) continue
                        val bRef = (cInsns[2] as? ReferenceInstruction)?.reference as? FieldReference
                        if (cInsns[0].opcode == Opcode.IGET_BOOLEAN &&
                            cInsns[1].opcode == Opcode.IF_EQZ &&
                            cInsns[2].opcode == Opcode.IGET_BYTE &&
                            bRef?.definingClass == chatCellType &&
                            bRef.name == targetDrawShareField &&
                            cInsns[3].opcode == Opcode.IF_EQZ
                        ) {
                            val constIdx = cInsns.indexOfFirst { it.opcode == Opcode.CONST_HIGH16 }
                            if (constIdx > 4) {
                                for (ni in 4 until constIdx) {
                                    cm.replaceInstruction(ni, "nop")
                                }
                            }
                        }
                        break
                    }
                    for (setM in ccCls.methods) {
                        val sInsns = setM.implementation?.instructions?.toList() ?: continue
                        val writesField = sInsns.any { insn ->
                            insn.opcode == Opcode.IPUT_BYTE &&
                                ((insn as? ReferenceInstruction)?.reference as? FieldReference)?.let {
                                    it.definingClass == chatCellType && it.name == targetDrawShareField && it.type == "B"
                                } == true
                        }
                        if (!writesField) continue

                        // Bypass channel-only isChannel() gate before `getCompactContentWidth() - getCompactSideButtonColumn()`
                        // Uses replaceInstruction only (zero index shift for downstream hooks in setM).
                        for (ci in 6 until sInsns.size) {
                            val cr = (sInsns[ci] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (cr.definingClass == chatCellType && cr.name == "getCompactSideButtonColumn" && cr.parameterTypes.isEmpty()) {
                                val hasCompactWidthBefore = (maxOf(0, ci - 4) until ci).any { wi ->
                                    val wr = (sInsns[wi] as? ReferenceInstruction)?.reference as? MethodReference
                                    wr != null && wr.definingClass == chatCellType && wr.name == "getCompactContentWidth"
                                }
                                if (!hasCompactWidthBefore) continue
                                for (gi in (ci - 3) downTo maxOf(0, ci - 14)) {
                                    if (sInsns[gi].opcode == Opcode.IF_NEZ &&
                                        gi >= 2 &&
                                        sInsns[gi - 1].opcode == Opcode.MOVE_RESULT &&
                                        sInsns[gi - 2].opcode == Opcode.INVOKE_VIRTUAL
                                    ) {
                                        val mr = (sInsns[gi - 2] as? ReferenceInstruction)?.reference as? MethodReference
                                        val dstReg = (sInsns[gi - 1] as? OneRegisterInstruction)?.registerA ?: -1
                                        if (mr != null &&
                                            mr.parameterTypes.isEmpty() &&
                                            mr.returnType == "Z" &&
                                            dstReg in 0..15
                                        ) {
                                            setM.replaceInstruction(gi - 2, "nop")
                                            setM.replaceInstruction(gi - 1, "const/4 v$dstReg, 0x1")
                                            break
                                        }
                                    }
                                }
                                break
                            }
                        }

                        // Locate the unconditional post-T8 merge point BEFORE bubble maxWidth is calculated:
                        // find `iget-byte T8` followed within 10 insns by `iput-byte T8`, then 2 `iput-boolean`
                        // instructions (`X8` on :goto_500, `O7` on :goto_502), and inject right after the 2nd
                        // `iput-boolean` so every path runs our hook before maxWidth reservation.
                        var hookIdx = -1
                        for (idx in sInsns.indices) {
                            if (sInsns[idx].opcode != Opcode.IPUT_BYTE) continue
                            val ref = (sInsns[idx] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (ref.definingClass != chatCellType || ref.name != targetDrawShareField || ref.type != "B") continue
                            val hasNearbyIget = (maxOf(0, idx - 10) until idx).any { j ->
                                sInsns[j].opcode == Opcode.IGET_BYTE &&
                                    ((sInsns[j] as? ReferenceInstruction)?.reference as? FieldReference)?.let {
                                        it.definingClass == chatCellType && it.name == targetDrawShareField && it.type == "B"
                                    } == true
                            }
                            if (!hasNearbyIget) continue
                            var boolPuts = 0
                            for (j in (idx + 1) until minOf(sInsns.size, idx + 8)) {
                                if (sInsns[j].opcode == Opcode.IPUT_BOOLEAN) {
                                    boolPuts++
                                    if (boolPuts == 2) {
                                        hookIdx = j + 1
                                        break
                                    }
                                }
                            }
                            if (hookIdx >= 0) break
                        }

                        // Also locate the reply-box maxWidth block where Telegram only subtracts share-button width
                        // when `T8 != 0 && isOutOwner`:
                        //   iget-byte vA, cellReg, T8
                        //   if-eqz vA, :skip
                        //   iget-boolean vB, cellReg, <Z field>
                        //   if-eqz vB, :skip
                        //   ... sub-int/2addr widthReg, vC
                        // Injecting right after `sub-int/2addr` (the :skip merge target) ensures BOTH incoming and
                        // outgoing wide reply bubbles reserve right-side space for Quick Share + Quick Save buttons.
                        var replyCapIdx = -1
                        var replyCellReg = -1
                        var replyWidthReg = -1
                        for (idx in 0 until sInsns.size - 6) {
                            if (sInsns[idx].opcode != Opcode.IGET_BYTE) continue
                            val ref = (sInsns[idx] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (ref.definingClass != chatCellType || ref.name != targetDrawShareField || ref.type != "B") continue
                            if (sInsns[idx + 1].opcode != Opcode.IF_EQZ) continue
                            if (sInsns[idx + 2].opcode != Opcode.IGET_BOOLEAN) continue
                            val zRef = (sInsns[idx + 2] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (zRef.definingClass != chatCellType || zRef.type != "Z") continue
                            if (sInsns[idx + 3].opcode != Opcode.IF_EQZ) continue
                            val cellReg = (sInsns[idx] as? TwoRegisterInstruction)?.registerB ?: continue
                            for (k in (idx + 4) until minOf(sInsns.size, idx + 10)) {
                                if (sInsns[k].opcode == Opcode.SUB_INT_2ADDR) {
                                    val wReg = (sInsns[k] as? TwoRegisterInstruction)?.registerA ?: continue
                                    if (cellReg <= 15 && wReg <= 15 && k + 2 < sInsns.size) {
                                        // Insert at k + 2 (strictly AFTER the labeled :cond_61cf instruction at k + 1),
                                        // because Dexlib2 keeps existing branch-target labels on the old instruction at k + 1.
                                        replyCapIdx = k + 2
                                        replyCellReg = cellReg
                                        replyWidthReg = wReg
                                    }
                                    break
                                }
                            }
                            if (replyCapIdx >= 0) break
                        }

                        // Inject higher index first so earlier hookIdx stays valid.
                        if (replyCapIdx >= 0) {
                            setM.addInstructions(
                                replyCapIdx,
                                """
                                    invoke-static {v$replyCellReg, v$replyWidthReg}, $HOOKS_CLASS->adjustReplyMaxWidthForQuickShare(Landroid/view/View;I)I
                                    move-result v$replyWidthReg
                                """.trimIndent(),
                            )
                        }

                        if (hookIdx >= 0) {
                            setM.addInstructions(
                                hookIdx,
                                "invoke-static/range {p0 .. p1}, $HOOKS_CLASS->maybeEnableQuickShareCell(Landroid/view/View;Ljava/lang/Object;)V",
                            )
                        } else {
                            val retIndices = sInsns.indices.filter { sInsns[it].opcode == Opcode.RETURN_VOID }.reversed()
                            for (retIdx in retIndices) {
                                setM.addInstructions(
                                    retIdx,
                                    "invoke-static/range {p0 .. p1}, $HOOKS_CLASS->maybeEnableQuickShareCell(Landroid/view/View;Ljava/lang/Object;)V",
                                )
                            }
                        }
                        break
                    }
                }
                break
            }

            // 1b. Hook MessageObject.needDrawShareButton() (p5()Z) structurally so Telegram's own
            // MessageObject.getMaxWidth() (m1) and ChatMessageCell.isDrawShareButton() (U) reserve
            // right-side share-button space across ALL group messages, forwards, and replies.
            var needShareMoType: String? = null
            var needShareMethodName: String? = null
            classDefForEach { moCls ->
                if (needShareMoType != null) return@classDefForEach
                for (m in moCls.methods) {
                    if (m.parameterTypes.isNotEmpty() || m.returnType != "Z") continue
                    val mInsns = m.implementation?.instructions?.toList() ?: continue
                    var hasReviewsBot = false
                    var hasReviewInsights = false
                    for (ins in mInsns) {
                        if (ins.opcode == Opcode.CONST_STRING || ins.opcode == Opcode.CONST_STRING_JUMBO) {
                            val s = ((ins as? ReferenceInstruction)?.reference as? StringReference)?.string ?: continue
                            if (s == "reviews_bot") hasReviewsBot = true
                            else if (s == "ReviewInsightsBot") hasReviewInsights = true
                        }
                    }
                    if (hasReviewsBot && hasReviewInsights) {
                        needShareMoType = moCls.type
                        needShareMethodName = m.name
                        return@classDefForEach
                    }
                }
            }
            if (needShareMoType != null && needShareMethodName != null) {
                mutableClassDefBy(needShareMoType!!).methods.firstOrNull {
                    it.name == needShareMethodName && it.parameterTypes.isEmpty() && it.returnType == "Z"
                }?.addInstructions(
                    0,
                    """
                        invoke-static/range {p0 .. p0}, $HOOKS_CLASS->shouldForceNeedDrawShareButton(Ljava/lang/Object;)Z
                        move-result v0
                        if-eqz v0, :vgram_orig_need_share
                        const/4 v0, 0x1
                        return v0
                        :vgram_orig_need_share
                        nop
                    """.trimIndent(),
                )
            }

            // Register bridge in ApplicationLoader.onCreate
            val shJavaName = sendHelperType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
            val bfJavaName = bulletinFactoryType?.removePrefix("L")?.removeSuffix(";")?.replace('/', '.') ?: ""
            val packedBridge = listOf(
                shJavaName,
                sendHelperGetInstName!!,
                sendHelperFwdName!!,
                userCfgGetIdName!!,
                cellAccountFieldName ?: "",
                groupMsgsFieldName ?: "",
                shareXFieldName ?: "",
                shareYFieldName ?: "",
                cellPaintMethodName ?: "",
                bfJavaName,
                bulletinOfName ?: "",
                bulletinShowSavedName ?: "",
                launchGetFragName ?: "",
                drawShareByteField ?: "",
            ).joinToString("|")

            mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                """
                const-string v0, "$packedBridge"
                invoke-static {v0}, $HOOKS_CLASS->registerQuickSaveBridge(Ljava/lang/String;)V
                """.trimIndent(),
            )

            // Hook ChatMessageCell.onTouchEvent(MotionEvent)Z at index 0
            ccCls.methods.firstOrNull {
                it.name == "onTouchEvent" &&
                    it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/view/MotionEvent;" &&
                    it.returnType == "Z"
            }?.addInstructions(
                0,
                """
                invoke-static/range {p0 .. p1}, $HOOKS_CLASS->onQuickSaveTouch(Landroid/view/View;Landroid/view/MotionEvent;)Z
                move-result v0
                if-eqz v0, :vg_qs_skip
                const/4 v0, 0x1
                return v0
                :vg_qs_skip
                nop
                """.trimIndent(),
            )
        
            // Structural resolution of native Telegram GPU OpenGL ES 3.0 ThanosEffect (TextureView + DrawingThread)
            var thanosThreadType: String? = null
            var thanosAnimateBitmapMethod: String? = null
            var thanosEffectType: String? = null
            var thanosSupportsMethod: String? = null
            var thanosThreadField: String? = null
            var thanosCallbackField: String? = null
            var thanosPendingField: String? = null
            var thanosPendingType: String? = null

            classDefForEach { cls ->
                if (thanosThreadType != null) return@classDefForEach
                val hasTransformFeedback = cls.methods.any { m ->
                    m.implementation?.instructions?.any { insn ->
                        val mr = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        mr != null && mr.definingClass == "Landroid/opengl/GLES30;" && mr.name == "glTransformFeedbackVaryings"
                    } == true
                }
                if (!hasTransformFeedback) return@classDefForEach
                val animM = cls.methods.firstOrNull { m ->
                    m.returnType == "V" &&
                        m.parameters.size == 4 &&
                        m.parameters[0].type == "Landroid/graphics/Matrix;" &&
                        m.parameters[1].type == "Landroid/graphics/Bitmap;" &&
                        m.parameters[2].type == "Ljava/lang/Runnable;" &&
                        m.parameters[3].type == "Ljava/lang/Runnable;"
                }
                if (animM != null) {
                    thanosThreadType = cls.type
                    thanosAnimateBitmapMethod = animM.name
                }
            }

            if (thanosThreadType != null) {
                classDefForEach { cls ->
                    if (thanosEffectType != null) return@classDefForEach
                    if (cls.superclass != "Landroid/view/TextureView;") return@classDefForEach
                    val tField = cls.fields.firstOrNull { it.type == thanosThreadType } ?: return@classDefForEach
                    val pField = cls.fields.firstOrNull { it.type == "Ljava/util/ArrayList;" } ?: return@classDefForEach
                    val supM = cls.methods.firstOrNull { m ->
                        (m.accessFlags and 0x8) != 0 && m.parameters.isEmpty() && m.returnType == "Z"
                    } ?: return@classDefForEach
                    val cbField = cls.fields.firstOrNull { f ->
                        f.type.startsWith("L") &&
                            f.type != thanosThreadType &&
                            f.type != "Ljava/util/ArrayList;" &&
                            f.type != "Ljava/lang/Runnable;" &&
                            f.type != "Ljava/lang/Boolean;" &&
                            classDefByOrNull(f.type)?.interfaces?.contains("Landroid/view/Choreographer\$FrameCallback;") == true
                    }
                    thanosEffectType = cls.type
                    thanosSupportsMethod = supM.name
                    thanosThreadField = tField.name
                    thanosCallbackField = cbField?.name ?: ""
                    thanosPendingField = pField.name
                }
                classDefForEach { cls ->
                    if (thanosPendingType != null) return@classDefForEach
                    val hasCtor = cls.methods.any { m ->
                        m.name == "<init>" &&
                            m.parameters.size == 4 &&
                            m.parameters[0].type == "Landroid/graphics/Matrix;" &&
                            m.parameters[1].type == "Landroid/graphics/Bitmap;" &&
                            m.parameters[2].type == "Ljava/lang/Runnable;" &&
                            m.parameters[3].type == "Ljava/lang/Runnable;"
                    }
                    if (hasCtor) {
                        thanosPendingType = cls.type
                    }
                }
            }

            if (thanosEffectType != null && thanosSupportsMethod != null && thanosThreadType != null && thanosAnimateBitmapMethod != null) {
                val effJava = thanosEffectType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
                val thrJava = thanosThreadType!!.removePrefix("L").removeSuffix(";").replace('/', '.')
                val pndJava = thanosPendingType?.removePrefix("L")?.removeSuffix(";")?.replace('/', '.') ?: ""
                val packedThanos = "$effJava|$thanosSupportsMethod|${thanosThreadField ?: ""}|${thanosCallbackField ?: ""}|${thanosPendingField ?: ""}|$thrJava|$thanosAnimateBitmapMethod|$pndJava"
                mutableClassDefBy(appLoaderDef).methods.firstOrNull {
                    it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
                }?.addInstructions(
                    0,
                    """
                    const-string v0, "$packedThanos"
                    invoke-static {v0}, $HOOKS_CLASS->registerThanosAnchors(Ljava/lang/String;)V
                    """.trimIndent(),
                )
            }

        }

        // Extended Share Menu (ShareAlert structural hooks: compact Author/Caption bar, overflow menu, folder tabs)
        val SHARE_MENU_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramShareMenu;"
        val tlExportedLinkType = findTlExportedMessageLinkType()
        var shareAlertType: String? = null
        classDefForEach { cls ->
            if (shareAlertType != null) return@classDefForEach
            val hasExportedLink = cls.fields.any { it.type == tlExportedLinkType }
            if (!hasExportedLink) return@classDefForEach
            val hasSingleStr = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "?single"
                } == true
            }
            if (hasSingleStr) {
                shareAlertType = cls.type
            }
        }
        shareAlertType?.let { saType ->
            val saCls = classDefByOrNull(saType)
            val mainCtor = saCls?.methods?.firstOrNull {
                it.name == "<init>" && it.parameters.size >= 11 && it.parameters[0].type == "Landroid/content/Context;"
            }
            if (saCls != null && mainCtor != null) {
                var frameLayoutField = ""
                var listAdapterField = ""
                var listAdapterType = ""
                var adapterDialogsField = ""
                var notifyMethodName = ""
                var gridViewField = ""
                var gridLayoutManagerField = ""
                var setSpanCountMethodName = ""
                var selectedDialogsField = ""
                var updateSelectedMethod = ""
                var currentAccountField = ""

                // 1. currentAccountField from BottomSheet superclass
                val superCls = saCls.superclass?.let { classDefByOrNull(it) }
                currentAccountField = superCls?.fields?.firstOrNull { it.type == "I" }?.name ?: ""

                // 2. listAdapterField (ShareDialogsAdapter: has ()V method calling ArrayList.clear & ArrayList.addAll)
                for (f in saCls.fields) {
                    val ft = f.type
                    if (!ft.startsWith("L") || ft.startsWith("Ljava/") || ft.startsWith("Landroid/") || ft.startsWith("Lorg/telegram/")) continue
                    val cand = classDefByOrNull(ft) ?: continue
                    for (m in cand.methods) {
                        if (m.parameters.isNotEmpty() || m.returnType != "V") continue
                        val insns = m.implementation?.instructions?.toList() ?: continue
                        var hasClear = false
                        var addAllIdx = -1
                        for ((idx, insn) in insns.withIndex()) {
                            val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (mref.definingClass == "Ljava/util/ArrayList;" && mref.name == "clear") hasClear = true
                            if (mref.definingClass == "Ljava/util/ArrayList;" && mref.name == "addAll") addAllIdx = idx
                        }
                        if (hasClear && addAllIdx != -1) {
                            listAdapterField = f.name
                            listAdapterType = ft
                            adapterDialogsField = cand.fields.firstOrNull { it.type == "Ljava/util/ArrayList;" }?.name ?: ""
                            for (j in (addAllIdx + 1) until minOf(insns.size, addAllIdx + 10)) {
                                val mref = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                                if (mref.parameterTypes.isEmpty() && mref.returnType == "V" && !mref.definingClass.startsWith("Ljava/")) {
                                    notifyMethodName = mref.name
                                    break
                                }
                            }
                            break
                        }
                    }
                    if (listAdapterField.isNotEmpty()) break
                }

                // 3. frameLayoutField, gridViewField, gridLayoutManagerField from mainCtor instructions
                val ctorInsns = mainCtor.implementation?.instructions?.toList() ?: emptyList()
                var listAdapterAssignIdx = -1
                for ((idx, insn) in ctorInsns.withIndex()) {
                    if (insn.opcode == Opcode.IPUT_OBJECT) {
                        val fref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (fref.definingClass != saType) continue
                        if (frameLayoutField.isEmpty() && fref.type == "Landroid/widget/FrameLayout;") {
                            frameLayoutField = fref.name
                        }
                        if (fref.name == listAdapterField && listAdapterAssignIdx == -1) {
                            listAdapterAssignIdx = idx
                        }
                    }
                }
                if (listAdapterAssignIdx > 0) {
                    // Find the gridViewField and gridLayoutManagerField assigned right before listAdapterField
                    for (idx in (listAdapterAssignIdx - 1) downTo maxOf(0, listAdapterAssignIdx - 120)) {
                        val insn = ctorInsns[idx]
                        if (insn.opcode != Opcode.IPUT_OBJECT) continue
                        val fref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (fref.definingClass != saType) continue
                        val ft = fref.type
                        if (!ft.startsWith("L") || ft.startsWith("Ljava/") || ft.startsWith("Landroid/")) continue
                        val fCls = classDefByOrNull(ft) ?: continue
                        if (gridLayoutManagerField.isEmpty()) {
                            val hasIntCtor = fCls.methods.any { it.name == "<init>" && it.parameters.size == 1 && it.parameters[0].type == "I" }
                            val intMethods = fCls.methods.filter { it.name != "<init>" && it.parameters.size == 1 && it.parameters[0].type == "I" && it.returnType == "V" }
                            if (hasIntCtor && intMethods.size == 1) {
                                gridLayoutManagerField = fref.name
                                setSpanCountMethodName = intMethods[0].name
                                continue
                            }
                        }
                        if (gridViewField.isEmpty() && gridLayoutManagerField.isNotEmpty()) {
                            // Main gridView is assigned right before its GridLayoutManager
                            val hasSetOverScroll = fCls.methods.any { it.name == "onDraw" || it.name == "onTouchEvent" || it.name == "onInterceptTouchEvent" }
                            if (hasSetOverScroll) {
                                gridViewField = fref.name
                                break
                            }
                        }
                    }
                }

                // 4. selectedDialogsField + updateSelectedMethod (R0(I)V)
                for (m in saCls.methods) {
                    if (m.parameters.size != 1 || m.parameters[0].type != "I" || m.returnType != "V") continue
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    if (insns.size < 8) continue
                    var candSparseField = ""
                    var callsSize = false
                    var callsBoolVoid = false
                    for (insn in insns.take(15)) {
                        val ref = (insn as? ReferenceInstruction)?.reference
                        if (insn.opcode == Opcode.IGET_OBJECT && ref is FieldReference && ref.definingClass == saType && candSparseField.isEmpty()) {
                            val ft = ref.type
                            if (ft.startsWith("L") && !ft.startsWith("Ljava/") && !ft.startsWith("Landroid/") && !ft.startsWith("Lorg/telegram/")) {
                                candSparseField = ref.name
                            }
                        } else if (ref is MethodReference) {
                            if (ref.parameterTypes.isEmpty() && ref.returnType == "I" && candSparseField.isNotEmpty()) {
                                callsSize = true
                            } else if (ref.definingClass == saType && ref.parameterTypes.size == 1 && ref.parameterTypes[0] == "Z" && ref.returnType == "V") {
                                callsBoolVoid = true
                            }
                        }
                    }
                    if (candSparseField.isNotEmpty() && callsSize && callsBoolVoid) {
                        selectedDialogsField = candSparseField
                        updateSelectedMethod = m.name
                        break
                    }
                }

                if (frameLayoutField.isNotEmpty() && gridViewField.isNotEmpty() && listAdapterField.isNotEmpty()) {
                    val packed = listOf(
                        frameLayoutField,
                        gridViewField,
                        gridLayoutManagerField,
                        listAdapterField,
                        selectedDialogsField,
                        updateSelectedMethod,
                        adapterDialogsField,
                        currentAccountField,
                        notifyMethodName,
                        setSpanCountMethodName,
                    ).joinToString("|")

                    mutableClassDefBy(saType).methods.firstOrNull {
                        it.name == "<init>" && it.parameters.size == mainCtor.parameters.size &&
                            it.parameters[0].type == "Landroid/content/Context;"
                    }?.let { mutCtor ->
                        val retIdx = mutCtor.implementation!!.instructions.indexOfLast { it.opcode == Opcode.RETURN_VOID }
                        if (retIdx >= 0) {
                            mutCtor.addInstructions(
                                retIdx,
                                """
                                move-object/from16 v0, p0
                                const-string v1, "$packed"
                                invoke-static {v0, v1}, $SHARE_MENU_CLASS->onShareAlertCreated(Ljava/lang/Object;Ljava/lang/String;)V
                                """.trimIndent(),
                            )
                        }
                    }

                    // 4a2. Fix ShareAlert SendButton (vv1 subclass with "AccDescrShareInChats"): pass H=true to super
                    // so the paper-plane icon is white (#FFFFFF) over the Monet accent fill instead of accent-on-accent.
                    for (f in saCls.fields) {
                        if (!f.type.startsWith("L") || f.type.startsWith("Landroid/") || f.type.startsWith("Ljava/")) continue
                        if (classDefByOrNull(f.type) == null) continue
                        val btnCls = mutableClassDefBy(f.type)
                        val isShareSendBtn = btnCls.methods.any { m ->
                            m.name == "onInitializeAccessibilityNodeInfo" &&
                                (m.implementation?.instructions?.any { ins ->
                                    (ins as? ReferenceInstruction)?.reference?.let {
                                        it is StringReference && it.string == "AccDescrShareInChats"
                                    } == true
                                } == true)
                        }
                        if (!isShareSendBtn) continue
                        for (ctor in btnCls.methods) {
                            if (ctor.name != "<init>") continue
                            if (ctor.parameterTypes.size != 3) continue
                            if (ctor.parameterTypes[0].toString() != saCls.type ||
                                ctor.parameterTypes[1].toString() != "Landroid/content/Context;") continue
                            val cInsns = ctor.implementation?.instructions?.toList() ?: continue
                            for (i in 1 until cInsns.size) {
                                val ins = cInsns[i]
                                if (ins.opcode != Opcode.INVOKE_DIRECT) continue
                                val mRef = (ins as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                                if (mRef.name != "<init>" || mRef.parameterTypes.size != 4) continue
                                if (mRef.parameterTypes[0].toString() != "I" ||
                                    mRef.parameterTypes[2].toString() != "Landroid/content/Context;" ||
                                    mRef.parameterTypes[3].toString() != "Z") continue
                                val five = ins as? FiveRegisterInstruction ?: continue
                                val flagReg = five.registerG
                                val prev = cInsns[i - 1]
                                if (prev.opcode == Opcode.CONST_4 &&
                                    (prev as? OneRegisterInstruction)?.registerA == flagReg &&
                                    (prev as? NarrowLiteralInstruction)?.narrowLiteral == 0) {
                                    ctor.replaceInstruction(i - 1, "const/4 v$flagReg, 0x1")
                                    break
                                }
                            }
                        }
                        break
                    }

                    // 4b. Patch ShareDialogsAdapter & ShareSearchAdapter onCreateViewHolder top spacer height
                    // so the position-0 spacer View natively includes our expanded headerFrame height.
                    val adapterTypes = mutableSetOf<String>()
                    for (f in saCls.fields) {
                        if (f.type.startsWith("L") && !f.type.startsWith("Landroid/") && !f.type.startsWith("Ljava/")) {
                            adapterTypes.add(f.type)
                        }
                    }
                    for (aType in adapterTypes) {
                        if (classDefByOrNull(aType) == null) continue
                        val aCls = mutableClassDefBy(aType)
                        for (m in aCls.methods) {
                            if (m.parameterTypes.size != 2 || m.parameterTypes[0].toString() != "Landroid/view/ViewGroup;" || m.parameterTypes[1].toString() != "I") continue
                            val aInsns = m.implementation?.instructions?.toList() ?: continue
                            // Pattern A (ShareDialogsAdapter): const/high16 56.0f (0x42600000) -> dp(F)I -> move-result rX -> <init>(II)V
                            var patchedSpacer = false
                            for (i in 0 until aInsns.size - 3) {
                                val ins = aInsns[i]
                                if (ins.opcode == Opcode.CONST_HIGH16 && (ins as? NarrowLiteralInstruction)?.narrowLiteral == 0x42600000) {
                                    for (j in (i + 1) until minOf(aInsns.size - 1, i + 8)) {
                                        if (aInsns[j].opcode == Opcode.MOVE_RESULT && aInsns[j + 1].opcode == Opcode.INVOKE_DIRECT) {
                                            val reg = (aInsns[j] as? OneRegisterInstruction)?.registerA ?: break
                                            if (reg <= 15) {
                                                m.addInstructions(
                                                    j + 1,
                                                    """
                                                        invoke-static {v$reg}, $SHARE_MENU_CLASS->adjustTopSpacerHeight(I)I
                                                        move-result v$reg
                                                    """.trimIndent(),
                                                )
                                                patchedSpacer = true
                                            }
                                            break
                                        }
                                    }
                                }
                                if (patchedSpacer) break
                            }
                            if (patchedSpacer) continue
                            // Pattern B (ShareSearchAdapter): getCurrentActionBarHeight()I -> move-result rX -> <init>(II)V
                            for (i in 0 until aInsns.size - 2) {
                                val ins = aInsns[i]
                                if (ins.opcode == Opcode.INVOKE_STATIC) {
                                    val mref = (ins as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                                    if (mref.name == "getCurrentActionBarHeight" && aInsns[i + 1].opcode == Opcode.MOVE_RESULT && aInsns[i + 2].opcode == Opcode.INVOKE_DIRECT) {
                                        val reg = (aInsns[i + 1] as? OneRegisterInstruction)?.registerA ?: continue
                                        if (reg <= 15) {
                                            m.addInstructions(
                                                i + 2,
                                                """
                                                    invoke-static {v$reg}, $SHARE_MENU_CLASS->adjustTopSpacerHeight(I)I
                                                    move-result v$reg
                                                """.trimIndent(),
                                            )
                                            break
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 4c. Patch ShareAlert ContainerView.onMeasure(II)V contentSize (main grid + search grid)
                    // so small folders include our expanded header height and never clip bottom rows behind Copy Link.
                    var shareCvType: String? = null
                    val shareCvSites = mutableListOf<Pair<Int, Int>>()
                    classDefForEach { cvCls ->
                        if (shareCvType != null) return@classDefForEach
                        // ShareAlert$ContainerView extends SizeNotifierFrameLayout (obfuscated), not FrameLayout directly.
                        val hasSaField = cvCls.fields.any { it.type == saType }
                        if (!hasSaField) return@classDefForEach
                        val om = cvCls.methods.firstOrNull {
                            it.name == "onMeasure" &&
                                it.parameterTypes.size == 2 &&
                                it.parameterTypes[0].toString() == "I" &&
                                it.parameterTypes[1].toString() == "I"
                        } ?: return@classDefForEach
                        val omInsns = om.implementation?.instructions?.toList() ?: return@classDefForEach
                        val has103 = omInsns.any {
                            it.opcode == Opcode.CONST_HIGH16 && (it as? NarrowLiteralInstruction)?.narrowLiteral == 0x42ce0000
                        }
                        if (!has103) return@classDefForEach
                        for (idx in omInsns.indices) {
                            val ins = omInsns[idx]
                            if (ins.opcode != Opcode.INVOKE_STATIC) continue
                            val mref = (ins as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (mref.definingClass != "Ljava/lang/Math;" || mref.name != "max") continue
                            for (k in (idx + 1) until minOf(omInsns.size - 1, idx + 8)) {
                                if (omInsns[k].opcode == Opcode.IGET && omInsns[k + 1].opcode == Opcode.ADD_INT_2ADDR) {
                                    val reg = (omInsns[k + 1] as? TwoRegisterInstruction)?.registerA ?: break
                                    if (reg <= 15 && k + 2 < omInsns.size) {
                                        shareCvSites.add((k + 2) to reg)
                                    }
                                    break
                                }
                            }
                        }
                        if (shareCvSites.isNotEmpty()) {
                            shareCvType = cvCls.type
                        }
                    }
                    if (shareCvType != null && shareCvSites.isNotEmpty()) {
                        mutableClassDefBy(shareCvType!!).methods.firstOrNull {
                            it.name == "onMeasure" && it.parameterTypes.size == 2
                        }?.let { mutOm ->
                            for ((insIdx, reg) in shareCvSites.sortedByDescending { it.first }) {
                                mutOm.addInstructions(
                                    insIdx,
                                    """
                                        invoke-static {v$reg}, $SHARE_MENU_CLASS->adjustContentSize(I)I
                                        move-result v$reg
                                    """.trimIndent(),
                                )
                            }
                        }
                    }
                }

                // 5. Hook SendMessagesHelper.forwardMessages (p0) + ShareAlert send lambda (r9a) for drop_author / hide_caption
                val sendHelperType2 = findControllerType("getSendMessagesHelper")
                if (sendHelperType2 != null) {
                    val shCls = classDefByOrNull(sendHelperType2)
                    val fwdMethod = shCls?.methods?.firstOrNull { m ->
                        m.returnType == "I" && m.parameters.size >= 10 &&
                            m.parameters[0].type == "Ljava/util/ArrayList;" &&
                            m.parameters[1].type == "J" &&
                            m.parameters[2].type == "Z" &&
                            m.parameters[3].type == "Z" &&
                            m.parameters[4].type == "Z"
                    }
                    if (fwdMethod != null) {
                        mutableClassDefBy(sendHelperType2).methods.firstOrNull {
                            it.name == fwdMethod.name && it.parameters.size == fwdMethod.parameters.size && it.returnType == "I"
                        }?.addInstructions(
                            0,
                            """
                            invoke-static/range {p0 .. p3}, $SHARE_MENU_CLASS->trySendEditedActive(Ljava/lang/Object;Ljava/util/ArrayList;J)Z
                            move-result v0
                            if-eqz v0, :vgram_fwd_continue
                            const/4 v0, 0x0
                            return v0
                            :vgram_fwd_continue
                            move/from16 v0, p4
                            invoke-static {v0}, $SHARE_MENU_CLASS->overrideActiveDropAuthor(Z)Z
                            move-result v0
                            move/from16 p4, v0
                            move/from16 v0, p5
                            invoke-static {v0}, $SHARE_MENU_CLASS->overrideActiveHideCaption(Z)Z
                            move-result v0
                            move/from16 p5, v0
                            """.trimIndent(),
                        )

                        // Find ShareAlert send lambda structurally
                        var sendLambdaType: String? = null
                        var sendLambdaField: String? = null
                        var sendLambdaMethod: String? = null
                        classDefForEach { cls ->
                            if (sendLambdaType != null) return@classDefForEach
                            val saF = cls.fields.firstOrNull { it.type == saType } ?: return@classDefForEach
                            val m = cls.methods.firstOrNull { candM ->
                                candM.parameters.size == 1 && candM.returnType == "V" &&
                                    candM.implementation?.instructions?.any { insn ->
                                        val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                        mref != null && mref.definingClass == sendHelperType2 && mref.name == fwdMethod.name
                                    } == true
                            }
                            if (m != null) {
                                sendLambdaType = cls.type
                                sendLambdaField = saF.name
                                sendLambdaMethod = m.name
                            }
                        }
                        val slType = sendLambdaType
                        val slField = sendLambdaField
                        val slMethod = sendLambdaMethod
                        if (slType != null && slField != null && slMethod != null) {
                            mutableClassDefBy(slType).methods.firstOrNull {
                                it.name == slMethod && it.parameters.size == 1 && it.returnType == "V"
                            }?.let { mutLambda ->
                                val retIndices = mutLambda.implementation!!.instructions
                                    .withIndex()
                                    .filter { it.value.opcode == Opcode.RETURN_VOID }
                                    .map { it.index }
                                    .sortedDescending()
                                for (rIdx in retIndices) {
                                    mutLambda.addInstructions(
                                        rIdx,
                                        "invoke-static {}, $SHARE_MENU_CLASS->endSend()V",
                                    )
                                }
                                mutLambda.addInstructions(
                                    0,
                                    """
                                    move-object/from16 v0, p0
                                    iget-object v0, v0, $slType->$slField:$saType
                                    invoke-static {v0}, $SHARE_MENU_CLASS->beginSend(Ljava/lang/Object;)V
                                    """.trimIndent(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
