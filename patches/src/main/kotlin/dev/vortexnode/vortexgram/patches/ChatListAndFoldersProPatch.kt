package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.replaceInstruction
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference

private const val CHAT_LIST_HELPER_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramChatList;"
private const val RECENT_CHATS_HELPER_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramRecentChats;"

private fun String.toJavaClassName(): String =
    removePrefix("L").removeSuffix(";").replace('/', '.')

private fun ClassDef.containsAllStrings(vararg needles: String): Boolean {
    val remaining = needles.toMutableSet()
    for (m in methods) {
        val insns = m.implementation?.instructions ?: continue
        for (insn in insns) {
            val str = ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string ?: continue
            if (remaining.remove(str) && remaining.isEmpty()) return true
        }
    }
    return false
}

@Suppress("unused")
val chatListAndFoldersProPatch = bytecodePatch(
    name = "Chat List & Folders Pro",
    description = "Chat list header, bottom bar & folder ergonomics (toggles start OFF):\n" +
        "• Live Downloads header button with circular progress ring & active counter\n" +
        "• Live Proxy header button with event-only ping (tap to re-check, long-tap for Proxy settings)\n" +
        "• Bottom bar modes: Standard, Compact, Hide on scroll, Hidden completely (with automatic overflow menu fallback)\n" +
        "• Customizable bottom bar tabs with drag-and-drop reordering and evenly spaced icons (keep both News and Contacts visible together)\n" +
        "• Quick long-tap menus on Chats & Settings bottom bar tabs\n" +
        "• Options to hide the floating New Chat and Stories camera buttons (FABs)" +
        "\n• Move All Chats & reorder folders freely without Premium (persisted locally)\n" +
        "• Folder tab styles (Icons+Text / Icons only / Text only), Starting folder, Hide All Chats\n" +
        "• Folder unread counters (Standard / Unmuted only / Hidden)" +
        "\n• Virtual Archive as a separate local folder tab (isolated from Telegram servers)" +
        "\n• 1-tap Mark all as read in folder tab menu, Create folders by type, Unblock all & Recalculate counters" +
        "\n• Folder tabs at the bottom of the screen (syncs with all 4 bottom-bar modes & removes top gap)" +
        "\n• Unread chats first (All unread / Unmuted only, placed right below pinned chats)" +
        "\n• Floating frosted-glass Recent Chats button inside open chats (draggable to either edge with 5/7/10 quick-switch avatars)",
    default = true,
) {
    compatibleWith(TELEGRAM_COMPAT)
    dependsOn(vortexGramCorePatch)

    execute {
        val baseFragmentType = findBaseFragmentType()
        val downloadCtrlType = findControllerType("getDownloadController")
        val dlCancelMethod = classDefByOrNull(downloadCtrlType)?.methods?.firstOrNull { m ->
            m.parameters.size == 1 && m.parameters[0].type == "Ljava/util/ArrayList;" && m.returnType == "V"
        }?.name.orEmpty()

        // 1. Locate MainTabsActivity structurally via unique string anchors
        var mainTabsDef: ClassDef? = null
        classDefForEach { cls ->
            if (mainTabsDef != null) return@classDefForEach
            if (cls.containsAllStrings("hasMainTabs", "needPhonebook", "my_profile", "AccDescrUnreadCount")) {
                mainTabsDef = cls
            }
        }

        // 2. Locate DialogsActivity structurally via superclass + strings + getDownloadController()
        var dialogsDef: ClassDef? = null
        classDefForEach { cls ->
            if (dialogsDef != null) return@classDefForEach
            if (cls.superclass != baseFragmentType) return@classDefForEach
            if (!cls.containsAllStrings("hasMainTabs", "folderId", "onlySelect")) return@classDefForEach
            val usesDownloadCtrl = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && ref.name == "getDownloadController"
                } == true
            }
            if (usesDownloadCtrl) {
                dialogsDef = cls
            }
        }

        // 3. Locate ChatActivity (Lvr1;) structurally for Saved Messages shortcut:
        //    BaseFragment subclass with Bundle keys "chat_id", "user_id", "message_id", "enc_id",
        //    with fallback directly from DialogsActivity's own Saved Messages opener ("user_id" -> <init>(Bundle)).
        var chatActivityType: String? = null
        classDefForEach { cls ->
            if (chatActivityType != null) return@classDefForEach
            if (cls.superclass != baseFragmentType) return@classDefForEach
            if (cls.containsAllStrings("chat_id", "user_id", "message_id", "enc_id")) {
                chatActivityType = cls.type
            }
        }
        if (chatActivityType == null && dialogsDef != null) {
            for (m in dialogsDef!!.methods) {
                if (chatActivityType != null) break
                val insns = m.implementation?.instructions?.toList() ?: continue
                for (i in insns.indices) {
                    val sRef = (insns[i] as? ReferenceInstruction)?.reference as? StringReference ?: continue
                    if (sRef.string == "user_id") {
                        for (j in (i + 1) until minOf(insns.size, i + 8)) {
                            val mRef = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (mRef.name == "<init>" && mRef.parameterTypes == listOf("Landroid/os/Bundle;")) {
                                val tCls = classDefByOrNull(mRef.definingClass)
                                if (tCls != null && tCls.superclass == baseFragmentType && mRef.definingClass != dialogsDef!!.type) {
                                    chatActivityType = mRef.definingClass
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Resolve MainTabsActivity metadata and hook createView + updateTabsVisibility(Z)V
        var mtWrapperField = ""
        var mtLayoutField = ""
        var mtTabsArrayField = ""
        var mtSetVisibleMethod = ""
        var mtHasNewsField = ""
        var mtHasCallsField = ""
        var mtNewsFragClass = ""
        var mtSettingsFragClass = ""
        var mtAccountSwitcherMethod = ""
        var mtFadeViewField = ""
        var mtIsVisibleMethod = ""

        val mtCls = mainTabsDef
        if (mtCls != null) {
            mtWrapperField = mtCls.instanceFields.firstOrNull {
                it.type == "Landroid/widget/FrameLayout;"
            }?.name.orEmpty()

            // Bottom fade/blur scrim view (Lcf6; extending Landroid/view/View;)
            mtFadeViewField = mtCls.instanceFields.firstOrNull { f ->
                f.type.startsWith("L") && !f.type.startsWith("Landroid/") && !f.type.startsWith("Ljava/") &&
                    classDefByOrNull(f.type)?.superclass == "Landroid/view/View;"
            }?.name.orEmpty()

            mtTabsArrayField = mtCls.instanceFields.firstOrNull {
                it.type.startsWith("[L") && it.type != "[Landroid/view/View;" && !it.type.startsWith("[Ljava/")
            }?.name.orEmpty()

            // Find updateTabsVisibility(Z)V: params=["Z"], return="V", invokes (View;ZZ)V >= 3 times
            val visMethod = mtCls.methods.firstOrNull { m ->
                if (m.parameters.size != 1 || m.parameters[0].type != "Z" || m.returnType != "V") return@firstOrNull false
                val visCalls = m.implementation?.instructions?.count { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && ref.parameterTypes == listOf("Landroid/view/View;", "Z", "Z") && ref.returnType == "V"
                } ?: 0
                visCalls >= 3
            }

            if (visMethod != null) {
                val insns = visMethod.implementation?.instructions?.toList().orEmpty()
                val firstVisRef = insns.firstNotNullOfOrNull { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (ref != null && ref.parameterTypes == listOf("Landroid/view/View;", "Z", "Z") && ref.returnType == "V") ref else null
                }
                if (firstVisRef != null) {
                    mtSetVisibleMethod = firstVisRef.name
                }
                // Layout field is read via IGET_OBJECT right before firstVisRef
                val layoutFieldRef = insns.firstNotNullOfOrNull { insn ->
                    if (insn.opcode != Opcode.IGET_OBJECT) return@firstNotNullOfOrNull null
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == mtCls.type && ref.name != mtTabsArrayField && ref.name != mtWrapperField) ref else null
                }
                if (layoutFieldRef != null) {
                    mtLayoutField = layoutFieldRef.name
                }
                // Extract boolean fields w (hasNews) and x (hasCalls) read in order in updateTabsVisibility
                val boolFields = insns.mapNotNull { insn ->
                    if (insn.opcode != Opcode.IGET_BOOLEAN) return@mapNotNull null
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == mtCls.type) ref.name else null
                }.distinct()
                if (boolFields.isNotEmpty()) mtHasNewsField = boolFields[0]
                if (boolFields.size >= 2) mtHasCallsField = boolFields[1]
            }

            // Find News (Lui7;) and Settings (Lg8a;) fragment classes strictly inside
            // MainTabsActivity.createViewPagerFragment(I)Lorg/telegram/ui/ActionBar/e; (a0(I)),
            // excluding mtCls.superclass (Llec;) and picking Settings (last Bundle ctor, after Calls Lh61;).
            val createFragMethod = mtCls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "I" &&
                    m.returnType == baseFragmentType
            }
            if (createFragMethod != null) {
                val bundleFragClasses = mutableListOf<String>()
                val insns = createFragMethod.implementation?.instructions?.toList().orEmpty()
                for (i in insns.indices) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.name != "<init>") continue
                    if (ref.definingClass == mtCls.superclass) continue
                    val targetCls = classDefByOrNull(ref.definingClass) ?: continue
                    if (targetCls.superclass != baseFragmentType) continue
                    if (ref.definingClass == "Lorg/telegram/ui/ContactsActivity;" ||
                        ref.definingClass == "Lorg/telegram/ui/ProfileActivity;" ||
                        ref.definingClass == dialogsDef?.type
                    ) continue
                    if (ref.parameterTypes.isEmpty() && mtNewsFragClass.isEmpty()) {
                        mtNewsFragClass = ref.definingClass.toJavaClassName()
                    } else if (ref.parameterTypes == listOf("Landroid/os/Bundle;")) {
                        val jName = ref.definingClass.toJavaClassName()
                        if (jName !in bundleFragClasses) bundleFragClasses.add(jName)
                    }
                }
                if (bundleFragClasses.isNotEmpty()) {
                    mtSettingsFragClass = bundleFragClasses.last()
                }
            }

            // Find Account Switcher method: (Landroid/view/View;)V invoking ItemOptions static builder
            val accMethod = mtCls.methods.firstOrNull { m ->
                m.parameters.size == 1 &&
                    m.parameters[0].type == "Landroid/view/View;" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.parameterTypes == listOf(baseFragmentType, "Landroid/view/View;")
                    } == true
            }
            if (accMethod != null) {
                mtAccountSwitcherMethod = accMethod.name
            }

            val mutMt = mutableClassDefBy(mtCls)
            // Hook MainTabsActivity.createView(Context)View before every return-object
            mutMt.methods.firstOrNull {
                it.name == "createView" && it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/content/Context;" &&
                    it.returnType == "Landroid/view/View;"
            }?.let { m ->
                val insns = m.implementation?.instructions?.toList().orEmpty()
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN_OBJECT }.reversed()
                for (idx in retIndices) {
                    m.addInstructions(
                        idx,
                        "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onMainTabsCreated(Ljava/lang/Object;)V",
                    )
                }
            }

            // Hook updateTabsVisibility(Z)V at index 0 (R8 overwrites p0 with boolean before return-void!)
            if (visMethod != null) {
                mutMt.methods.firstOrNull {
                    it.name == visMethod.name && it.parameters.size == 1 &&
                        it.parameters[0].type == "Z" && it.returnType == "V"
                }?.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p1}, $CHAT_LIST_HELPER_CLASS->onMainTabsVisibilityUpdated(Ljava/lang/Object;Z)V",
                )
            }

            // Hook bottom-fade updater (j0()V: reads mtFadeViewField and calls setAlpha + setVisibility)
            // at index 0 (R8 overwrites p0 before return-void) so hidden/scrolled bar never restores the dark gradient!
            if (mtFadeViewField.isNotEmpty()) {
                val fadeUpdater = mtCls.methods.firstOrNull { m ->
                    if (m.parameters.isNotEmpty() || m.returnType != "V") return@firstOrNull false
                    val insns = m.implementation?.instructions ?: return@firstOrNull false
                    var readsFade = false
                    var callsAlpha = false
                    var callsVis = false
                    for (insn in insns) {
                        val fRef = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        if (fRef != null && fRef.definingClass == mtCls.type && fRef.name == mtFadeViewField) {
                            readsFade = true
                        }
                        val mRef = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        if (mRef != null && mRef.name == "setAlpha") callsAlpha = true
                        if (mRef != null && mRef.name == "setVisibility") callsVis = true
                    }
                    readsFade && callsAlpha && callsVis
                }
                if (fadeUpdater != null) {
                    mutMt.methods.firstOrNull {
                        it.name == fadeUpdater.name && it.parameters.isEmpty() && it.returnType == "V"
                    }?.addInstructions(
                        0,
                        """
                        invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->shouldSuppressBottomFade(Ljava/lang/Object;)Z
                        move-result v0
                        if-eqz v0, :vg_keep_fade
                        return-void
                        :vg_keep_fade
                        """.trimIndent(),
                    )
                }
            }

            // 4b. Hook MainTabsLayout.onMeasure(II)V (Lth6;) to equalize visible tab widths & spacing,
            // and resolve AnimatedLinearLayout.isViewVisible(View)Z (Lon;->d) structurally.
            if (mtLayoutField.isNotEmpty()) {
                val mtLayoutType = mtCls.instanceFields.firstOrNull { it.name == mtLayoutField }?.type.orEmpty()
                val mtLayoutCls = if (mtLayoutType.isNotEmpty()) classDefByOrNull(mtLayoutType) else null
                if (mtLayoutCls != null) {
                    val mtSuperType = mtLayoutCls.superclass.orEmpty()
                    val mtSuperCls = if (mtSuperType.isNotEmpty()) classDefByOrNull(mtSuperType) else null
                    if (mtSuperCls != null) {
                        mtIsVisibleMethod = mtSuperCls.methods.firstOrNull { m ->
                            m.parameters.size == 1 &&
                                m.parameters[0].type == "Landroid/view/View;" &&
                                m.returnType == "Z"
                        }?.name.orEmpty()
                    }
                    val mutTabsLayout = mutableClassDefBy(mtLayoutCls)
                    mutTabsLayout.methods.firstOrNull {
                        it.name == "onMeasure" && it.parameters.size == 2 &&
                            it.parameters[0].type == "I" && it.parameters[1].type == "I" &&
                            it.returnType == "V"
                    }?.let { m ->
                        val insns = m.implementation?.instructions?.toList().orEmpty()
                        var hookIdx = -1
                        var thisReg = -1
                        var sumMethodName = ""
                        for (idx in insns.indices.reversed()) {
                            val insn = insns[idx]
                            val mRef = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (mRef.definingClass == mtSuperType &&
                                mRef.parameterTypes.isEmpty() &&
                                mRef.returnType == "V" &&
                                insn is FiveRegisterInstruction
                            ) {
                                hookIdx = idx
                                thisReg = insn.registerC
                                sumMethodName = mRef.name
                                break
                            }
                        }
                        if (hookIdx >= 0 && thisReg >= 0 && sumMethodName.isNotEmpty()) {
                            // Insert AFTER Lon;->a()V (at hookIdx + 1, right before return-void) because
                            // the loop exit label (:cond_20c) targets hookIdx directly and would otherwise
                            // jump over instructions inserted before hookIdx. Then re-invoke Lon;->a()V
                            // so sumWidthOfAllVisibleChild reflects the equalized child widths.
                            m.addInstructions(
                                hookIdx + 1,
                                """
                                invoke-static/range {v$thisReg .. v$thisReg}, $CHAT_LIST_HELPER_CLASS->equalizeBottomBarTabWidths(Landroid/view/ViewGroup;)V
                                invoke-virtual/range {v$thisReg .. v$thisReg}, $mtSuperType->$sumMethodName()V
                                """.trimIndent(),
                            )
                        }
                    }
                }
            }

            // 4c. Native 5th ViewPager slot (position=4) for Contacts when News is also active (hasNews==true),
            // so tapping Contacts stays inside MainTabsActivity with the bottom bar visible and highlighted.
            if (mtHasNewsField.isNotEmpty() && createFragMethod != null) {
                // (1) Expand boolean[4] page-flags array (Lqh6;->H:[Z) to size 5 in constructor
                val pageFlagsField = mtCls.instanceFields.firstOrNull { it.type == "[Z" }?.name.orEmpty()
                if (pageFlagsField.isNotEmpty()) {
                    mutMt.methods.firstOrNull { it.name == "<init>" && it.parameters.isEmpty() }?.let { ctor ->
                        val insns = ctor.implementation?.instructions?.toList().orEmpty()
                        for (idx in insns.indices) {
                            val insn = insns[idx]
                            if (insn.opcode == Opcode.IPUT_OBJECT) {
                                val fRef = (insn as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.definingClass == mtCls.type && fRef.name == pageFlagsField) {
                                    for (back in (idx - 1) downTo maxOf(0, idx - 5)) {
                                        val bInsn = insns[back]
                                        if (bInsn.opcode == Opcode.CONST_4 &&
                                            (bInsn as? NarrowLiteralInstruction)?.narrowLiteral == 4 &&
                                            bInsn is OneRegisterInstruction
                                        ) {
                                            ctor.replaceInstruction(back, "const/4 v${bInsn.registerA}, 0x5")
                                            break
                                        }
                                    }
                                    break
                                }
                            }
                        }
                    }
                }

                // (2) Patch tabIndex->position mapper (v0(I)I): when tab==2 (Contacts) and hasNews==true, return 4
                mutMt.methods.firstOrNull { m ->
                    m.parameters.size == 1 && m.parameters[0].type == "I" && m.returnType == "I" &&
                        m.implementation?.instructions?.any { insn ->
                            val fRef = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            fRef != null && fRef.definingClass == mtCls.type && fRef.name == mtHasNewsField
                        } == true
                }?.addInstructions(
                    0,
                    """
                    const/4 v0, 0x2
                    if-ne p1, v0, :vg_stock_tab_pos
                    iget-boolean v0, p0, ${mtCls.type}->$mtHasNewsField:Z
                    if-eqz v0, :vg_stock_tab_pos
                    const/4 v0, 0x4
                    return v0
                    :vg_stock_tab_pos
                    """.trimIndent(),
                )

                // (3) Patch createViewPagerFragment (h0(I)): when position==4, create ContactsActivity(hasMainTabs=true)
                mutMt.methods.firstOrNull {
                    it.name == createFragMethod.name && it.parameters.size == 1 &&
                        it.parameters[0].type == "I" && it.returnType == baseFragmentType
                }?.addInstructions(
                    0,
                    """
                    const/4 v0, 0x4
                    if-ne p1, v0, :vg_stock_frag_slot
                    invoke-static {}, $CHAT_LIST_HELPER_CLASS->createContactsTabFragment()Ljava/lang/Object;
                    move-result-object v0
                    if-eqz v0, :vg_stock_frag_slot
                    check-cast v0, $baseFragmentType
                    return-object v0
                    :vg_stock_frag_slot
                    """.trimIndent(),
                )

                // (4) Expand ViewPagerFixed.Adapter.getItemCount() (Ldl0;->e()I) from 4 to 5 for ViewPagerActivity (Lu3f;)
                val vpActType = mtCls.superclass.orEmpty()
                val vpActCls = if (vpActType.isNotEmpty()) classDefByOrNull(vpActType) else null
                val vpCreate = vpActCls?.methods?.firstOrNull {
                    it.name == "createView" && it.parameters.size == 1 &&
                        it.parameters[0].type == "Landroid/content/Context;"
                }
                if (vpCreate != null) {
                    val insns = vpCreate.implementation?.instructions?.toList().orEmpty()
                    var adapterType = ""
                    for (idx in insns.indices) {
                        val mRef = (insns[idx] as? ReferenceInstruction)?.reference as? MethodReference
                        if (mRef != null && mRef.name == "setAdapter" && mRef.parameterTypes.size == 1) {
                            for (back in (idx - 1) downTo maxOf(0, idx - 8)) {
                                if (insns[back].opcode == Opcode.NEW_INSTANCE) {
                                    val tRef = (insns[back] as? ReferenceInstruction)?.reference as? TypeReference
                                    if (tRef != null) {
                                        adapterType = tRef.type
                                        break
                                    }
                                }
                            }
                            if (adapterType.isNotEmpty()) break
                        }
                    }
                    val adapterCls = if (adapterType.isNotEmpty()) classDefByOrNull(adapterType) else null
                    if (adapterCls != null) {
                        val mutAdapter = mutableClassDefBy(adapterCls)
                        mutAdapter.methods.firstOrNull { m ->
                            m.parameters.isEmpty() && m.returnType == "I"
                        }?.let { countMethod ->
                            val cInsns = countMethod.implementation?.instructions?.toList().orEmpty()
                            for (idx in 0 until cInsns.size - 1) {
                                val insn = cInsns[idx]
                                val next = cInsns[idx + 1]
                                if (insn.opcode == Opcode.CONST_4 &&
                                    (insn as? NarrowLiteralInstruction)?.narrowLiteral == 4 &&
                                    insn is OneRegisterInstruction &&
                                    next.opcode == Opcode.RETURN &&
                                    (next as? OneRegisterInstruction)?.registerA == insn.registerA
                                ) {
                                    countMethod.replaceInstruction(idx, "const/4 v${insn.registerA}, 0x5")
                                    break
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Resolve DialogsActivity metadata and hook lifecycle, Downloads, FAB, and 3-dots menu
        var dlgDownloadsItemField = ""
        var dlgOverflowItemField = ""
        var dlgFabField = ""
        var dlgStoriesFabField = ""
        var dlgStoriesVisMethod = ""
        var dlListField = ""
        var dlSparseField = ""
        var dlMsgFileNameMethod = ""
        var dlFileLoaderIsLoadingMethod = ""
        var itemOptAddMethod = ""
        var itemOptDividerMethod = ""
        var itemOptShowMethod = ""
        var itemOptClass = ""
        var itemOptFactoryMethod = ""

        val dlgCls = dialogsDef
        if (dlgCls != null) {
            // 5a. Find x5(ZZ)V: downloads state updater
            val dlUpdateMethod = dlgCls.methods.firstOrNull { m ->
                if (m.parameters.size != 2 || m.parameters[0].type != "Z" || m.parameters[1].type != "Z" || m.returnType != "V") {
                    return@firstOrNull false
                }
                val insns = m.implementation?.instructions ?: return@firstOrNull false
                var hasDlCtrl = false
                var hasFileLoader = false
                for (insn in insns) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    if (ref.name == "getDownloadController") hasDlCtrl = true
                    if (ref.name == "getFileLoader") hasFileLoader = true
                }
                hasDlCtrl && hasFileLoader
            }

            if (dlUpdateMethod != null) {
                val insns = dlUpdateMethod.implementation?.instructions?.toList().orEmpty()
                for (insn in insns) {
                    val mref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (mref != null) {
                        if (dlMsgFileNameMethod.isEmpty() &&
                            mref.parameterTypes.isEmpty() &&
                            mref.returnType == "Ljava/lang/String;" &&
                            mref.definingClass != dlgCls.type &&
                            !mref.definingClass.startsWith("Ljava/") &&
                            !mref.definingClass.startsWith("Landroid/")
                        ) {
                            dlMsgFileNameMethod = mref.name
                        }
                        if (dlFileLoaderIsLoadingMethod.isEmpty() &&
                            mref.parameterTypes.size == 1 &&
                            mref.parameterTypes[0].toString() == "Ljava/lang/String;" &&
                            mref.returnType == "Z" &&
                            !mref.definingClass.startsWith("Ljava/") &&
                            !mref.definingClass.startsWith("Landroid/")
                        ) {
                            dlFileLoaderIsLoadingMethod = mref.name
                        }
                    }
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (ref.definingClass == downloadCtrlType) {
                        if (ref.type == "Ljava/util/ArrayList;" && dlListField.isEmpty()) dlListField = ref.name
                        if (ref.type == "Landroid/util/SparseArray;" && dlSparseField.isEmpty()) dlSparseField = ref.name
                    }
                    if (ref.definingClass == dlgCls.type && dlgDownloadsItemField.isEmpty()) {
                        // In x5(ZZ)V, h0 is the field checked with getAlpha() == 1.0f after SparseArray.size()
                        val idx = insns.indexOf(insn)
                        val nextWindow = insns.subList(idx, minOf(idx + 8, insns.size))
                        val checksAlpha = nextWindow.any { w ->
                            ((w as? ReferenceInstruction)?.reference as? MethodReference)?.name == "getAlpha"
                        }
                        if (checksAlpha) {
                            dlgDownloadsItemField = ref.name
                        }
                    }
                }
            }

            // 5b. Find New Chat FAB field (u0:Ljl4; = FragmentFloatingButton):
            // Structural fingerprint: field whose class defines setImageResource(I)V + updateColors()V
            // and is initialized via the 2-arg constructor (Landroid/content/Context;L...;)V
            // (distinguishing u0 New Chat FAB from v0 3-arg Stories/Camera FAB).
            val fabFieldTypes = dlgCls.fields.map { it.type }.distinct().filter { fType ->
                val fCls = classDefByOrNull(fType) ?: return@filter false
                val hasSetImg = fCls.methods.any { it.name == "setImageResource" && it.parameters.size == 1 && it.parameters[0].type == "I" }
                val hasUpdColors = fCls.methods.any { it.name == "updateColors" && it.parameters.isEmpty() }
                hasSetImg && hasUpdColors
            }.toSet()

            if (fabFieldTypes.isNotEmpty()) {
                for (m in dlgCls.methods) {
                    if (dlgFabField.isNotEmpty() && dlgStoriesFabField.isNotEmpty()) break
                    val insns = m.implementation?.instructions?.toList() ?: continue
                    for (i in insns.indices) {
                        if (insns[i].opcode != Opcode.IPUT_OBJECT) continue
                        val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (fRef.definingClass != dlgCls.type || fRef.type !in fabFieldTypes) continue
                        val has2ArgContextCtor = (maxOf(0, i - 6) until i).any { j ->
                            val mRef = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                            mRef != null && mRef.definingClass == fRef.type && mRef.name == "<init>" &&
                                mRef.parameterTypes.size == 2 && mRef.parameterTypes[0] == "Landroid/content/Context;"
                        }
                        if (has2ArgContextCtor && dlgFabField.isEmpty()) {
                            dlgFabField = fRef.name
                        }
                        val has3ArgStoriesCtor = (maxOf(0, i - 6) until i).any { j ->
                            val mRef = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                            mRef != null && mRef.definingClass == fRef.type && mRef.name == "<init>" &&
                                mRef.parameterTypes.size == 3 && mRef.parameterTypes[1] == "Landroid/content/Context;"
                        }
                        if (has3ArgStoriesCtor && dlgStoriesFabField.isEmpty()) {
                            dlgStoriesFabField = fRef.name
                        }
                    }
                }
            }

            // 5b2. Find DialogsActivity.updateStoriesVisibility(Z)V (calls getLastStoryViewer)
            dlgStoriesVisMethod = dlgCls.methods.firstOrNull { m ->
                m.parameters.size == 1 && m.parameters[0].type == "Z" && m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference
                        ref is MethodReference && ref.name == "getLastStoryViewer"
                    } == true
            }?.name.orEmpty()

            // 5c. Find 3-dots overflow ItemOptions builder method (g5()V)
            val overflowMethod = dlgCls.methods.firstOrNull { m ->
                if (m.parameters.isNotEmpty() || m.returnType != "V") return@firstOrNull false
                val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                if (insns.size < 80) return@firstOrNull false
                val firstBuilder = insns.take(15).firstNotNullOfOrNull { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (ref != null && ref.parameterTypes == listOf(baseFragmentType, "Landroid/view/View;")) ref else null
                } ?: return@firstOrNull false
                val optType = firstBuilder.returnType
                val addCalls = insns.count { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && ref.definingClass == optType &&
                        ref.parameterTypes == listOf("I", "Ljava/lang/CharSequence;", "Ljava/lang/Runnable;", "Z") &&
                        ref.returnType == "V"
                }
                addCalls >= 3
            }

            var itemOptType = ""
            if (overflowMethod != null) {
                val insns = overflowMethod.implementation?.instructions?.toList().orEmpty()
                // Overflow anchor field (l0) is read right before ItemOptions.makeOptions(this, l0)
                for (i in 0 until minOf(15, insns.size)) {
                    val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                    if (fRef != null && fRef.definingClass == dlgCls.type && insns[i].opcode == Opcode.IGET_OBJECT) {
                        dlgOverflowItemField = fRef.name
                        break
                    }
                }
                val builderRef = insns.take(15).firstNotNullOfOrNull { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    if (ref != null && ref.parameterTypes == listOf(baseFragmentType, "Landroid/view/View;")) ref else null
                }
                itemOptType = builderRef?.returnType.orEmpty()
                if (builderRef != null) {
                    itemOptClass = builderRef.definingClass.toJavaClassName()
                    itemOptFactoryMethod = builderRef.name
                }
                if (itemOptType.isNotEmpty()) {
                    itemOptAddMethod = insns.firstNotNullOfOrNull { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        if (ref != null && ref.definingClass == itemOptType &&
                            ref.parameterTypes == listOf("I", "Ljava/lang/CharSequence;", "Ljava/lang/Runnable;", "Z") &&
                            ref.returnType == "V"
                        ) ref.name else null
                    }.orEmpty()

                    // Find divider()V (called multiple times between add() calls) and show()V (called right before setMaxHeight/a0(F)V)
                    val noArgCalls = insns.mapIndexedNotNull { idx, insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        if (ref != null && ref.definingClass == itemOptType &&
                            ref.parameterTypes.isEmpty() && ref.returnType == "V"
                        ) idx to ref.name else null
                    }
                    // show() is the no-arg call immediately followed within 6 insns by a (F)V call on itemOptType
                    for ((idx, name) in noArgCalls) {
                        val nextWindow = insns.subList(idx + 1, minOf(idx + 8, insns.size))
                        val followedByFloat = nextWindow.any { w ->
                            val r = (w as? ReferenceInstruction)?.reference as? MethodReference
                            r != null && r.definingClass == itemOptType && r.parameterTypes == listOf("F") && r.returnType == "V"
                        }
                        if (followedByFloat) {
                            itemOptShowMethod = name
                        }
                    }
                    itemOptDividerMethod = noArgCalls.firstOrNull { it.second != itemOptShowMethod }?.second.orEmpty()
                }
            }

            val mutDlg = mutableClassDefBy(dlgCls)

            // Hook 5A: DialogsActivity.createView(Context)View
            mutDlg.methods.firstOrNull {
                it.name == "createView" && it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/content/Context;" &&
                    it.returnType == "Landroid/view/View;"
            }?.let { m ->
                val insns = m.implementation?.instructions?.toList().orEmpty()
                val retIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN_OBJECT }.reversed()
                for (idx in retIndices) {
                    m.addInstructions(
                        idx,
                        "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onDialogsCreated(Ljava/lang/Object;)V",
                    )
                }
            }

            // Hook 5B: DialogsActivity.onResume()V at index 0 (safe against R8 p0 reuse)
            mutDlg.methods.firstOrNull {
                it.name == "onResume" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onDialogsResume(Ljava/lang/Object;)V",
            )

            // Hook 5C: DialogsActivity.onPause()V at index 0
            mutDlg.methods.firstOrNull {
                it.name == "onPause" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onDialogsPause(Ljava/lang/Object;)V",
            )

            // Hook 5D: DialogsActivity.onFragmentDestroy()V at index 0
            mutDlg.methods.firstOrNull {
                it.name == "onFragmentDestroy" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onDialogsDestroy(Ljava/lang/Object;)V",
            )

            // Hook 5E: DialogsActivity.x5(ZZ)V at index 0 (R8 overwrites p0 with o0 before return-void!)
            if (dlUpdateMethod != null) {
                mutDlg.methods.firstOrNull {
                    it.name == dlUpdateMethod.name && it.parameters.size == 2 &&
                        it.parameters[0].type == "Z" && it.parameters[1].type == "Z" && it.returnType == "V"
                }?.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onDownloadsStateChanged(Ljava/lang/Object;)V",
                )
            }

            // Hook 5F: DialogsActivity.g5()V (3-dots overflow menu — inject fallback items right before show())
            if (overflowMethod != null && itemOptType.isNotEmpty() && itemOptShowMethod.isNotEmpty()) {
                mutDlg.methods.firstOrNull {
                    it.name == overflowMethod.name && it.parameters.isEmpty() && it.returnType == "V"
                }?.let { m ->
                    val insns = m.implementation?.instructions?.toList().orEmpty()
                    val showIndices = insns.indices.filter { i ->
                        val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.definingClass == itemOptType &&
                            ref.name == itemOptShowMethod && ref.parameterTypes.isEmpty() && ref.returnType == "V"
                    }.reversed()
                    for (idx in showIndices) {
                        val regOpt = (insns[idx] as? FiveRegisterInstruction)?.registerC ?: continue
                        // Only inject in the final (main chat list) branch, or guard inside Java helper (it checks folderId == 0)
                        m.addInstructions(
                            idx,
                            """
                            invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->stashDialogsForOverflow(Ljava/lang/Object;)V
                            invoke-static/range {v$regOpt .. v$regOpt}, $CHAT_LIST_HELPER_CLASS->onDialogsOverflowMenu(Ljava/lang/Object;)V
                            """.trimIndent(),
                        )
                    }
                }
            }

            // Hook 4E: Hybrid Chats long-tap menu inside MainTabsActivity.s0(View)Z
            // Injects VortexGram quick actions right before ItemOptions.show() so Telegram's
            // native folder list stays 100% intact.
            if (mtCls != null && itemOptType.isNotEmpty() && itemOptShowMethod.isNotEmpty()) {
                val chatsLongTapMethod = mtCls.methods.firstOrNull { m ->
                    m.parameters.size == 1 &&
                        m.parameters[0].type == "Landroid/view/View;" &&
                        m.returnType == "Z" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == itemOptType &&
                                ref.name == itemOptShowMethod && ref.parameterTypes.isEmpty()
                        } == true
                }
                if (chatsLongTapMethod != null) {
                    val mutMt2 = mutableClassDefBy(mtCls)
                    val mutChatsLt = mutMt2.methods.firstOrNull {
                        it.name == chatsLongTapMethod.name &&
                            it.parameters.size == 1 &&
                            it.parameters[0].type == "Landroid/view/View;" &&
                            it.returnType == "Z"
                    }
                    if (mutChatsLt != null) {
                        val ltInsns = mutChatsLt.implementation?.instructions?.toList().orEmpty()
                        val showIdx = ltInsns.indexOfLast { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == itemOptType &&
                                ref.name == itemOptShowMethod && ref.parameterTypes.isEmpty()
                        }
                        if (showIdx >= 0) {
                            val optReg = (ltInsns[showIdx] as? FiveRegisterInstruction)?.registerC
                            if (optReg != null) {
                                mutChatsLt.addInstructions(
                                    showIdx,
                                    "invoke-static/range {v$optReg .. v$optReg}, $CHAT_LIST_HELPER_CLASS->onChatsLongTapMenu(Ljava/lang/Object;)V",
                                )
                            }
                        }
                        // Stage 5.2a fix2: hide "All Chats" in Chats long-tap folder popup when Hide All Chats is enabled
                        val ltInsnsNow = mutChatsLt.implementation!!.instructions.toList()
                        for (idx in 0 until ltInsnsNow.size - 1) {
                            val ref = (ltInsnsNow[idx] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                            if (ref.parameterTypes.isEmpty() && ref.returnType == "Ljava/util/ArrayList;" &&
                                !ref.definingClass.startsWith("Ljava/") &&
                                !ref.definingClass.startsWith("Landroid/") &&
                                ltInsnsNow[idx + 1].opcode == Opcode.MOVE_RESULT_OBJECT
                            ) {
                                val listReg = (ltInsnsNow[idx + 1] as OneRegisterInstruction).registerA
                                mutChatsLt.addInstructions(
                                    idx + 2,
                                    """
                                    invoke-static {v0, v$listReg}, $CHAT_LIST_HELPER_CLASS->filterFoldersForLongTap(Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/ArrayList;
                                    move-result-object v$listReg
                                    """.trimIndent(),
                                )
                                break
                            }
                        }
                    }
                }
            }

            // Hook 5G: DialogsActivity FAB visibility/counter update methods at index 0 (R8 overwrites p0 in Q2/s5!)
            if (dlgFabField.isNotEmpty()) {
                mutDlg.methods.filter { m ->
                    m.parameters.isEmpty() && m.returnType == "V" && m.name != "createView" &&
                        m.implementation?.instructions?.any { insn ->
                            val fRef = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            fRef != null && fRef.definingClass == dlgCls.type && fRef.name == dlgFabField
                        } == true
                }.forEach { m ->
                    m.addInstructions(
                        0,
                        "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->enforceFabVisibility(Ljava/lang/Object;)V",
                    )
                }
            }

            // Hook 5H: Native DialogsActivity RecyclerView.OnScrollListener.onScrolled(RV, dx, dy) at index 0
            val createViewDlg = dlgCls.methods.firstOrNull {
                it.name == "createView" && it.parameters.size == 1 &&
                    it.parameters[0].type == "Landroid/content/Context;" &&
                    it.returnType == "Landroid/view/View;"
            }
            val cvInsns = createViewDlg?.implementation?.instructions?.toList().orEmpty()
            var scrollListenerType: String? = null
            for (i in cvInsns.indices) {
                val ref = (cvInsns[i] as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                if (ref.name == "setOnScrollListener" && ref.parameterTypes.size == 1) {
                    for (j in maxOf(0, i - 6) until i) {
                        val newRef = (cvInsns[j] as? ReferenceInstruction)?.reference
                        if (cvInsns[j].opcode == Opcode.NEW_INSTANCE && newRef != null) {
                            scrollListenerType = newRef.toString()
                            break
                        }
                    }
                    if (scrollListenerType != null) break
                }
            }
            if (scrollListenerType != null) {
                classDefByOrNull(scrollListenerType)?.let { slCls ->
                    val mutSl = mutableClassDefBy(slCls)
                    mutSl.methods.firstOrNull { m ->
                        m.parameters.size == 2 &&
                            m.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                            m.parameters[1].type == "I" &&
                            m.returnType == "V"
                    }?.addInstructions(
                        0,
                        "invoke-static/range {p2 .. p2}, $CHAT_LIST_HELPER_CLASS->onDialogsScrollStateChanged(I)V",
                    )
                    mutSl.methods.firstOrNull { m ->
                        m.parameters.size == 3 &&
                            m.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                            m.parameters[1].type == "I" &&
                            m.parameters[2].type == "I" &&
                            m.returnType == "V"
                    }?.addInstructions(
                        0,
                        "invoke-static/range {p1 .. p3}, $CHAT_LIST_HELPER_CLASS->onDialogsScrolled(Landroid/view/View;II)V",
                    )
                }
            }
        }

        // 5b. Stage 5.2a: Folders, Reorder All Chats without Premium, Tab Style, Start Folder, Counters
        val msgCtrlType = findControllerType("getMessagesController")
        val userConfigType = findControllerType("getUserConfig")
        var msgGetFiltersMethod = ""
        var msgGetDialogsMethod = ""
        var msgIsMutedMethod = ""
        var dialogFilterType = ""
        var dfIdField = ""
        var dfNameField = ""
        var dfOrderField = ""
        var dfDialogsField = ""
        var dfDialogsOnlyField = ""
        var dfIsDefaultMethod = ""
        var dfIncludesDialogMethod = ""
        var dfUnreadCountField = ""
        var filterTabsViewType = ""
        var addTabMethodName = ""
        var dlgUpdateTabsMethod = ""
        var dlgScrollToFilterMethod = ""
        var delegateDialogsField = ""
        var dfFlagsField = ""
        var msgMarkDialogAsReadMethod = ""
        var msgMarkMentionsReadMethod = ""
        var msgMarkDialogUnreadMethod = ""
        var msgLoadDialogsMethod = ""
        var msgUnblockPeerMethod = ""
        var msgBlockedPeersField = ""
        var msgLoadRemoteFiltersMethod = ""
        val tlUpdateDialogFiltersOrderType = findTlUpdateDialogFiltersOrderType()
        val tlUpdateDialogFilterType = findTlUpdateDialogFilterType()
        val tlDialogFilterTlType = findTlDialogFilterType()
        val tlDialogType = findTlDialogType()
        val tlChatType = findTlChatType()
        val tlReadMentionsType = findTlReadMentionsType()
        val tlMarkDialogUnreadType = findTlMarkDialogUnreadType()
        val tlGetDialogsType = findTlGetDialogsType()
        val tlContactsUnblockType = findTlContactsUnblockType()
        val tlGetDialogFiltersHolderType = findTlGetDialogFiltersHolderType()
        var privacyIsBlockedField = ""

        // 5b.1 Resolve DialogsActivity.updateFilterTabs(ZZ)V, FilterTabsView, addTab, scrollToFilterId(I)V
        if (dialogsDef != null) {
            val mutDlg = mutableClassDefBy(dialogsDef!!)
            val updateTabsM = mutDlg.methods.firstOrNull { m ->
                m.parameters.size == 2 &&
                    m.parameters[0].type == "Z" &&
                    m.parameters[1].type == "Z" &&
                    m.returnType == "V" &&
                    m.implementation?.instructions?.any { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null &&
                            ref.parameterTypes.size == 7 &&
                            ref.parameterTypes[0].toString() == "I" &&
                            ref.parameterTypes[1].toString() == "I" &&
                            ref.parameterTypes[2].toString() == "Ljava/lang/String;" &&
                            ref.parameterTypes[3].toString() == "Ljava/util/ArrayList;" &&
                            ref.parameterTypes[4].toString() == "Z" &&
                            ref.parameterTypes[5].toString() == "Z" &&
                            ref.parameterTypes[6].toString() == "Z" &&
                            ref.returnType == "V"
                    } == true
            }
            if (updateTabsM != null) {
                dlgUpdateTabsMethod = updateTabsM.name
                val addRef = updateTabsM.implementation!!.instructions
                    .mapNotNull { (it as? ReferenceInstruction)?.reference as? MethodReference }
                    .firstOrNull {
                        it.parameterTypes.size == 7 &&
                            it.parameterTypes[2].toString() == "Ljava/lang/String;" &&
                            it.parameterTypes[3].toString() == "Ljava/util/ArrayList;" &&
                            it.returnType == "V"
                    }
                if (addRef != null) {
                    filterTabsViewType = addRef.definingClass
                    addTabMethodName = addRef.name
                }
                updateTabsM.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onBeforeUpdateFilterTabs(Ljava/lang/Object;)V",
                )
            }

            if (filterTabsViewType.isNotEmpty()) {
                val scrollM = mutDlg.methods.firstOrNull { m ->
                    m.parameters.size == 1 &&
                        m.parameters[0].type == "I" &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == filterTabsViewType && ref.name == "getTabsCount"
                        } == true
                }
                if (scrollM != null) {
                    dlgScrollToFilterMethod = scrollM.name
                }
                // Stage 5.2a fix2: smart Back press in DialogsActivity.onBackPressed(Z)Z
                val backM = mutDlg.methods.firstOrNull { m ->
                    m.name == "onBackPressed" && m.parameters.size == 1 && m.parameters[0].type == "Z" && m.returnType == "Z"
                }
                if (backM != null) {
                    val bInsns = backM.implementation!!.instructions.toList()
                    for (i in 4 until bInsns.size) {
                        if (bInsns[i].opcode != Opcode.IF_EQ) continue
                        val prevIget = bInsns[i - 1]
                        val prevCast = bInsns[i - 2]
                        val prevMove = bInsns[i - 3]
                        val prevGet = bInsns[i - 4]
                        val getRef = (prevGet as? ReferenceInstruction)?.reference as? MethodReference
                        val igetRef = (prevIget as? ReferenceInstruction)?.reference as? FieldReference
                        if (prevIget.opcode == Opcode.IGET && igetRef?.type == "I" &&
                            prevCast.opcode == Opcode.CHECK_CAST &&
                            prevMove.opcode == Opcode.MOVE_RESULT_OBJECT &&
                            getRef != null && getRef.definingClass == "Ljava/util/ArrayList;" && getRef.name == "get"
                        ) {
                            val ifInsn = bInsns[i] as TwoRegisterInstruction
                            val curReg = ifInsn.registerA
                            val firstReg = ifInsn.registerB
                            // Find dead scratch register from ArrayList.isEmpty() -> move-result above
                            var scratchReg = 4
                            for (k in (i - 5) downTo maxOf(0, i - 10)) {
                                if (bInsns[k].opcode == Opcode.MOVE_RESULT) {
                                    val r = (bInsns[k] as OneRegisterInstruction).registerA
                                    if (r != curReg && r != firstReg) {
                                        scratchReg = r
                                        break
                                    }
                                }
                            }
                            backM.addInstructions(
                                i,
                                """
                                move-object/from16 v$scratchReg, p0
                                if-eqz p1, :vg_bp_probe
                                invoke-static {v$scratchReg, v$curReg, v$firstReg}, $CHAT_LIST_HELPER_CLASS->handleFolderBackPressed(Ljava/lang/Object;II)I
                                move-result v$scratchReg
                                goto :vg_bp_res
                                :vg_bp_probe
                                invoke-static {v$scratchReg, v$curReg, v$firstReg}, $CHAT_LIST_HELPER_CLASS->probeFolderBackPressed(Ljava/lang/Object;II)I
                                move-result v$scratchReg
                                :vg_bp_res
                                if-eqz v$scratchReg, :vg_orig_back_check
                                if-lez v$scratchReg, :vg_allow_exit
                                const/4 v$scratchReg, 0x0
                                return v$scratchReg
                                :vg_allow_exit
                                move v$curReg, v$firstReg
                                :vg_orig_back_check
                                """.trimIndent(),
                            )
                            break
                        }
                    }
                }
            }
        }

        // 5b.2 Resolve FiltersSetupActivity.saveOrder -> msgGetFiltersMethod, dialogFilterType, dfIdField
        val filtersSetupDef = classDefByOrNull("Lorg/telegram/ui/FiltersSetupActivity;")
        if (filtersSetupDef != null) {
            val mutFsa = mutableClassDefBy(filtersSetupDef)
            val saveOrderM = mutFsa.methods.firstOrNull { m ->
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref != null && (ref.toString().contains("TL_messages_updateDialogFiltersOrder") || ref.toString().contains(tlUpdateDialogFiltersOrderType))
                } == true
            }
            if (saveOrderM != null) {
                val insns = saveOrderM.implementation!!.instructions.toList()
                for (i in insns.indices) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference
                    if (ref is MethodReference && ref.definingClass == msgCtrlType &&
                        ref.parameterTypes.isEmpty() && ref.returnType == "Ljava/util/ArrayList;"
                    ) {
                        msgGetFiltersMethod = ref.name
                    }
                    if (ref is FieldReference && ref.type == "I" &&
                        insns[i].opcode == Opcode.IGET &&
                        (insns.getOrNull(i - 1) as? ReferenceInstruction)?.reference?.toString()
                            ?.let { it.contains("TL_messages_updateDialogFiltersOrder;->order") || it.contains("$tlUpdateDialogFiltersOrderType->order") } == true
                    ) {
                        dialogFilterType = ref.definingClass
                        dfIdField = ref.name
                    }
                }
                if (dialogFilterType.isEmpty()) {
                    for (insn in insns) {
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                        if (insn.opcode == Opcode.IGET && ref.type == "I" &&
                            ref.definingClass != filtersSetupDef.type &&
                            !ref.definingClass.startsWith("Lorg/telegram/")
                        ) {
                            dialogFilterType = ref.definingClass
                            dfIdField = ref.name
                            break
                        }
                    }
                }
                // Double-guard: strip virtual Archive ID 99999 from TL_messages_updateDialogFiltersOrder before sendRequest
                val reqReg = insns.firstOrNull {
                    it.opcode == Opcode.NEW_INSTANCE &&
                        (it as? ReferenceInstruction)?.reference?.toString()?.let { s -> s.contains("TL_messages_updateDialogFiltersOrder") || s.contains(tlUpdateDialogFiltersOrderType) } == true
                }?.let { (it as OneRegisterInstruction).registerA }
                val sendIdx = insns.indexOfFirst {
                    val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && ref.name == "sendRequest"
                }
                if (reqReg != null && sendIdx > 0) {
                    saveOrderM.addInstructions(
                        sendIdx,
                        "invoke-static/range {v$reqReg .. v$reqReg}, $CHAT_LIST_HELPER_CLASS->stripVirtualArchiveOrder(Ljava/lang/Object;)V",
                    )
                }
                saveOrderM.addInstructions(
                    0,
                    """
                    invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onLocalFolderOrderChanged(Ljava/lang/Object;)V
                    invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->stripVirtualArchiveFromFilters(Ljava/lang/Object;)V
                    """.trimIndent(),
                )
            }

            // Strip virtual Archive before FiltersSetupActivity.updateRows(Z)V renders the list
            if (msgGetFiltersMethod.isNotEmpty()) {
                mutFsa.methods.firstOrNull { m ->
                    m.parameters.size == 1 && m.parameters[0].type == "Z" && m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == msgCtrlType && ref.name == msgGetFiltersMethod
                        } == true
                }?.addInstructions(
                    0,
                    "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->stripVirtualArchiveFromFilters(Ljava/lang/Object;)V",
                )
            }

            // Attach 1-tap "Create folders by type" ActionBar button in FiltersSetupActivity.onResume()V
            mutFsa.methods.firstOrNull {
                it.name == "onResume" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onFiltersSetupResumed(Ljava/lang/Object;)V",
            )
        }

        // 5b.3 Resolve DialogFilter fields (name, dialogs, isDefault)
        if (dialogFilterType.isNotEmpty()) {
            classDefByOrNull(dialogFilterType)?.let { dfCls ->
                dfNameField = dfCls.fields.firstOrNull { it.type == "Ljava/lang/String;" }?.name.orEmpty()
                dfIsDefaultMethod = dfCls.methods.firstOrNull { m ->
                    m.parameters.isEmpty() && m.returnType == "Z" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            ref != null && ref.definingClass == dialogFilterType && ref.name == dfIdField
                        } == true
                }?.name.orEmpty()
                val incM = dfCls.methods.firstOrNull { m ->
                    m.parameters.size == 4 &&
                        m.parameters[1].type == "J" &&
                        m.parameters[2].type == tlDialogType &&
                        m.parameters[3].type == "Z" &&
                        m.returnType == "Z"
                }
                dfIncludesDialogMethod = incM?.name.orEmpty()
                dfFlagsField = incM?.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                    if (insn.opcode != Opcode.IGET) return@firstNotNullOfOrNull null
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == dialogFilterType && ref.type == "I" && ref.name != dfIdField) ref.name else null
                }.orEmpty()
                val ctor = dfCls.methods.firstOrNull { it.name == "<init>" && it.parameters.isEmpty() }
                var seenSparse = false
                for (insn in (ctor?.implementation?.instructions ?: emptyList())) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    if (insn.opcode == Opcode.IPUT_OBJECT && ref.definingClass == dialogFilterType) {
                        if (ref.type.contains("LongSparseIntArray")) {
                            seenSparse = true
                        } else if (seenSparse && ref.type == "Ljava/util/ArrayList;") {
                            if (dfDialogsField.isEmpty()) {
                                dfDialogsField = ref.name
                            } else {
                                dfDialogsOnlyField = ref.name
                                break
                            }
                        }
                    }
                }
            }
        }

        // 5b.4 Resolve MessagesController methods (getDialogs, isDialogMuted) & bypass forced All-Chats reset in C5(Z)V
        if (msgCtrlType.isNotEmpty()) {
            classDefByOrNull(msgCtrlType)?.let { mcCls ->
                val mutMc = mutableClassDefBy(mcCls)
                msgGetDialogsMethod = mutMc.methods.firstOrNull { m ->
                    m.parameters.size == 1 && m.parameters[0].type == "I" &&
                        m.returnType == "Ljava/util/ArrayList;" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == "Landroid/util/SparseArray;" && ref.name == "get"
                        } == true
                }?.name.orEmpty()

                msgIsMutedMethod = mutMc.methods.firstOrNull { m ->
                    m.parameters.size == 3 &&
                        m.parameters[0].type == "J" &&
                        m.parameters[1].type == "J" &&
                        m.parameters[2].type == tlChatType &&
                        m.returnType == "Z" &&
                        m.implementation?.instructions?.any { insn ->
                            ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "notify2_"
                        } == true
                }?.name.orEmpty()

                msgMarkDialogAsReadMethod = mutMc.methods.firstOrNull { m ->
                    m.returnType == "V" &&
                        m.parameters.map { it.type } == listOf("J", "I", "I", "I", "Z", "J", "I", "Z", "I")
                }?.name.orEmpty()

                msgMarkMentionsReadMethod = mutMc.methods.firstOrNull { m ->
                    m.returnType == "V" &&
                        m.parameters.map { it.type } == listOf("J", "J") &&
                        m.implementation?.instructions?.any { insn ->
                            (insn as? ReferenceInstruction)?.reference?.toString()?.let { s -> s.contains("TL_messages_readMentions") || s.contains(tlReadMentionsType) } == true
                        } == true
                }?.name.orEmpty()

                msgMarkDialogUnreadMethod = mutMc.methods.firstOrNull { m ->
                    m.returnType == "V" &&
                        m.parameters.map { it.type } == listOf("J", "Z") &&
                        m.implementation?.instructions?.any { insn ->
                            (insn as? ReferenceInstruction)?.reference?.toString()?.let { s -> s.contains("TL_messages_markDialogUnread") || s.contains(tlMarkDialogUnreadType) } == true
                        } == true
                }?.name.orEmpty()

                msgLoadDialogsMethod = mutMc.methods.firstOrNull { m ->
                    m.returnType == "V" &&
                        m.parameters.size == 5 &&
                        m.parameters[0].type == "I" &&
                        m.parameters[1].type == "I" &&
                        m.parameters[2].type == "I" &&
                        m.parameters[3].type == "Z" &&
                        m.implementation?.instructions?.any { insn ->
                            (insn as? ReferenceInstruction)?.reference?.toString()?.let { s -> s.contains("TL_messages_getDialogs") || s.contains(tlGetDialogsType) } == true
                        } == true
                }?.name.orEmpty()

                msgUnblockPeerMethod = mutMc.methods.firstOrNull { m ->
                    val pts = m.parameters.map { it.type }
                    m.returnType == "V" &&
                        (pts == listOf("J") || pts == listOf("Ljava/lang/Runnable;", "J")) &&
                        m.implementation?.instructions?.any { insn ->
                            (insn as? ReferenceInstruction)?.reference?.toString()?.let { s ->
                                s.contains("TL_contacts_unblock") || s.contains(tlContactsUnblockType)
                            } == true
                        } == true
                }?.name.orEmpty()

                msgLoadRemoteFiltersMethod = mutMc.methods.firstOrNull { m ->
                    val pts = m.parameters.map { it.type }
                    m.returnType == "V" &&
                        (pts == listOf("Z") || (pts.size == 2 && pts[0] == "Z" && pts[1].startsWith("L"))) &&
                        m.implementation?.instructions?.any { insn ->
                            (insn as? ReferenceInstruction)?.reference?.toString()?.let { s ->
                                s.contains("TL_messages_getDialogFilters") || s.contains(tlGetDialogFiltersHolderType)
                            } == true
                        } == true
                }?.name.orEmpty()

                if (dialogFilterType.isNotEmpty() && dfIsDefaultMethod.isNotEmpty()) {
                    val updatePremFiltersM = mutMc.methods.firstOrNull { m ->
                        m.parameters.size == 1 && m.parameters[0].type == "Z" && m.returnType == "V" &&
                            m.implementation?.instructions?.let { insns ->
                                val hasIsDef = insns.any {
                                    val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                                    ref != null && ref.definingClass == dialogFilterType && ref.name == dfIsDefaultMethod
                                }
                                val hasRemove = insns.any {
                                    val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                                    ref != null && ref.definingClass == "Ljava/util/ArrayList;" && ref.name == "remove"
                                }
                                val hasAddAt = insns.any {
                                    val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                                    ref != null && ref.definingClass == "Ljava/util/ArrayList;" && ref.name == "add" && ref.parameterTypes.size == 2
                                }
                                hasIsDef && hasRemove && hasAddAt
                            } == true
                    }
                    if (updatePremFiltersM != null) {
                        val insns = updatePremFiltersM.implementation!!.instructions.toList()
                        for (i in 0 until insns.size - 1) {
                            val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                            if (ref != null && ref.definingClass == dialogFilterType && ref.name == dfIsDefaultMethod &&
                                insns[i + 1].opcode == Opcode.MOVE_RESULT
                            ) {
                                val resReg = (insns[i + 1] as OneRegisterInstruction).registerA
                                updatePremFiltersM.addInstructions(i + 2, "const/4 v$resReg, 0x1")
                                break
                            }
                        }
                    }
                }
            }
        }

        // 5b.5 Unlock moving "All Chats" without Premium in TouchHelperCallback (Lgc4;) + save order on drop
        if (filterTabsViewType.isNotEmpty()) {
            var touchHelperDef: ClassDef? = null
            classDefForEach { cls ->
                if (touchHelperDef != null) return@classDefForEach
                val hasFsaCtor = cls.methods.any {
                    it.name == "<init>" && it.parameters.size == 1 &&
                        it.parameters[0].type == "Lorg/telegram/ui/FiltersSetupActivity;"
                }
                val hasTabsCtor = cls.methods.any {
                    it.name == "<init>" && it.parameters.size == 1 &&
                        it.parameters[0].type == filterTabsViewType
                }
                if (hasFsaCtor && hasTabsCtor) {
                    touchHelperDef = cls
                }
            }
            if (touchHelperDef != null) {
                val mutTh = mutableClassDefBy(touchHelperDef!!)
                val flagsM = mutTh.methods.firstOrNull { m ->
                    m.parameters.size == 2 &&
                        m.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                        m.returnType == "I"
                }
                if (flagsM != null && userConfigType.isNotEmpty()) {
                    val insns = flagsM.implementation!!.instructions.toList()
                    for (i in 0 until insns.size - 1) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        if (ref != null && ref.definingClass == userConfigType &&
                            ref.parameterTypes.isEmpty() && ref.returnType == "Z" &&
                            insns[i + 1].opcode == Opcode.MOVE_RESULT
                        ) {
                            val resReg = (insns[i + 1] as OneRegisterInstruction).registerA
                            flagsM.addInstructions(i + 2, "const/4 v$resReg, 0x1")
                            break
                        }
                    }
                }

                val moveM = mutTh.methods.firstOrNull { m ->
                    m.parameters.size == 3 &&
                        m.parameters[0].type == "Landroidx/recyclerview/widget/RecyclerView;" &&
                        m.returnType == "Z"
                }
                if (moveM != null && userConfigType.isNotEmpty()) {
                    val insns = moveM.implementation!!.instructions.toList()
                    if (dialogFilterType.isNotEmpty()) {
                        for (insn in insns) {
                            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                            if (insn.opcode == Opcode.IPUT && ref.definingClass == dialogFilterType && ref.type == "I") {
                                dfOrderField = ref.name
                                break
                            }
                        }
                    }
                    val returnIndices = insns.indices.filter { insns[it].opcode == Opcode.RETURN }
                    for (retIdx in returnIndices.asReversed()) {
                        val retReg = (insns[retIdx] as OneRegisterInstruction).registerA
                        val label = "vg_skip_order_$retIdx"
                        val scratch = if (retReg == 1) 2 else 1
                        moveM.addInstructions(
                            retIdx,
                            """
                            if-eqz v$retReg, :$label
                            const/4 v$scratch, 0x0
                            invoke-static {v$scratch}, $CHAT_LIST_HELPER_CLASS->onLocalFolderOrderChanged(Ljava/lang/Object;)V
                            :$label
                            """.trimIndent(),
                        )
                    }
                    val insnsAfter = moveM.implementation!!.instructions.toList()
                    for (i in 0 until insnsAfter.size - 1) {
                        val ref = (insnsAfter[i] as? ReferenceInstruction)?.reference as? MethodReference
                        if (ref != null && ref.definingClass == userConfigType &&
                            ref.parameterTypes.isEmpty() && ref.returnType == "Z" &&
                            insnsAfter[i + 1].opcode == Opcode.MOVE_RESULT
                        ) {
                            val resReg = (insnsAfter[i + 1] as OneRegisterInstruction).registerA
                            moveM.addInstructions(i + 2, "const/4 v$resReg, 0x1")
                            break
                        }
                    }
                }
            }
        }

        // 5b.6 Hook FilterTabsView.addTab(IILString;ArrayList;ZZZ)V for Hide All Chats + Tab Style
        if (filterTabsViewType.isNotEmpty() && addTabMethodName.isNotEmpty()) {
            classDefByOrNull(filterTabsViewType)?.let { ftvCls ->
                val mutFtv = mutableClassDefBy(ftvCls)
                val addTabM = mutFtv.methods.firstOrNull { m ->
                    m.name == addTabMethodName && m.parameters.size == 7 && m.returnType == "V"
                }
                if (addTabM != null) {
                    val insns = addTabM.implementation!!.instructions.toList()
                    val tabInitIdx = insns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        insn.opcode == Opcode.INVOKE_DIRECT &&
                            ref != null && ref.name == "<init>" &&
                            ref.parameterTypes.size == 4 &&
                            ref.parameterTypes[0].toString() == filterTabsViewType &&
                            ref.parameterTypes[1].toString() == "I" &&
                            ref.parameterTypes[2].toString() == "Ljava/lang/CharSequence;" &&
                            ref.parameterTypes[3].toString() == "Z"
                    }
                    if (tabInitIdx > 0) {
                        addTabM.addInstructions(
                            tabInitIdx,
                            """
                            move-object/from16 v1, p0
                            move-object/from16 v2, p3
                            move/from16 v3, p6
                            invoke-static {v1, v2, v3}, $CHAT_LIST_HELPER_CLASS->formatFolderTabTitle(Landroid/view/View;Ljava/lang/CharSequence;Z)Ljava/lang/CharSequence;
                            move-result-object p3
                            """.trimIndent(),
                        )
                    }
                    addTabM.addInstructions(
                        0,
                        """
                        if-eqz p6, :vg_keep_all_chats
                        move-object/from16 v0, p0
                        invoke-static {v0}, $CHAT_LIST_HELPER_CLASS->shouldSkipAllChatsTab(Landroid/view/View;)Z
                        move-result v0
                        if-eqz v0, :vg_keep_all_chats
                        return-void
                        :vg_keep_all_chats
                        """.trimIndent(),
                    )
                }
            }
        }

        // 5b.6b Hook FilterTabsView$TabView.onDraw(Canvas)V right before drawRoundRect for unmuted counter tint
        if (filterTabsViewType.isNotEmpty()) {
            var tabViewDef: ClassDef? = null
            classDefForEach { cls ->
                if (tabViewDef != null) return@classDefForEach
                if (cls.superclass != "Landroid/view/View;") return@classDefForEach
                val hasParentTabs = cls.fields.any { it.type == filterTabsViewType }
                if (!hasParentTabs) return@classDefForEach
                val hasDrawRr = cls.methods.any { m ->
                    m.name == "onDraw" && m.parameters.size == 1 &&
                        m.parameters[0].type == "Landroid/graphics/Canvas;" &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.definingClass == "Landroid/graphics/Canvas;" && ref.name == "drawRoundRect"
                        } == true
                }
                if (hasDrawRr) tabViewDef = cls
            }
            if (tabViewDef != null) {
                val mutTv = mutableClassDefBy(tabViewDef!!)
                val onDrawM = mutTv.methods.firstOrNull {
                    it.name == "onDraw" && it.parameters.size == 1 && it.parameters[0].type == "Landroid/graphics/Canvas;"
                }
                if (onDrawM != null) {
                    val insns = onDrawM.implementation!!.instructions.toList()
                    val rrIdx = insns.indexOfFirst { insn ->
                        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.definingClass == "Landroid/graphics/Canvas;" && ref.name == "drawRoundRect"
                    }
                    if (rrIdx > 0) {
                        val paintReg = (insns[rrIdx] as? FiveRegisterInstruction)?.registerG
                        if (paintReg != null && paintReg < 16) {
                            onDrawM.addInstructions(
                                rrIdx,
                                "invoke-static {v0, v$paintReg}, $CHAT_LIST_HELPER_CLASS->tintUnmutedTabCounter(Landroid/view/View;Landroid/graphics/Paint;)V",
                            )
                        }
                    }
                }
            }
        }

        // 5b.7 Hook DialogsActivity$FilterTabsViewDelegate.getTabCounter(I)I (Lxe3;->p(I)I)
        if (dialogsDef != null && filterTabsViewType.isNotEmpty()) {
            val delegateIface = classDefByOrNull(filterTabsViewType)?.methods?.firstOrNull {
                it.name == "setDelegate" && it.parameters.size == 1
            }?.parameters?.get(0)?.type.orEmpty()
            if (delegateIface.isNotEmpty()) {
                var dlgDelegateDef: ClassDef? = null
                classDefForEach { cls ->
                    if (dlgDelegateDef != null) return@classDefForEach
                    if (!cls.interfaces.contains(delegateIface)) return@classDefForEach
                    val hasDlgField = cls.fields.any { it.type == dialogsDef!!.type }
                    if (hasDlgField) {
                        dlgDelegateDef = cls
                    }
                }
                if (dlgDelegateDef != null) {
                    delegateDialogsField = dlgDelegateDef!!.fields.firstOrNull { it.type == dialogsDef!!.type }?.name.orEmpty()
                    val mutDel = mutableClassDefBy(dlgDelegateDef!!)
                    val counterM = mutDel.methods.firstOrNull { m ->
                        m.parameters.size == 1 && m.parameters[0].type == "I" && m.returnType == "I" &&
                            m.implementation?.instructions?.any { insn ->
                                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                ref != null && ref.definingClass == filterTabsViewType && ref.name == "getDefaultTabId"
                            } == true
                    }
                    if (counterM != null && dialogFilterType.isNotEmpty()) {
                        dfUnreadCountField = counterM.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                            if (insn.opcode != Opcode.IGET) return@firstNotNullOfOrNull null
                            val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                            if (ref != null && ref.definingClass == dialogFilterType && ref.type == "I") ref.name else null
                        }.orEmpty()
                    }
                    counterM?.addInstructions(
                        0,
                        """
                        invoke-static/range {p0 .. p1}, $CHAT_LIST_HELPER_CLASS->overrideTabCounter(Ljava/lang/Object;I)I
                        move-result v0
                        if-ltz v0, :vg_orig_tab_cnt
                        return v0
                        :vg_orig_tab_cnt
                        """.trimIndent(),
                    )
                }
            }
        }

        // 5b.8 Stage 5.2b: DialogsActivity.getDialogsArray(IIIZ)ArrayList -> live Archive dialogs for virtual tab 99999
        // Hook right AFTER iget-object (before return-object) so :cond_348/:cond_34f labels never jump over our hook!
        if (dialogsDef != null && dialogFilterType.isNotEmpty() && dfDialogsField.isNotEmpty()) {
            val mutDlg = mutableClassDefBy(dialogsDef!!)
            val getDialogsArrM = mutDlg.methods.firstOrNull { m ->
                m.parameters.map { it.type } == listOf("I", "I", "I", "Z") &&
                    m.returnType == "Ljava/util/ArrayList;"
            }
            if (getDialogsArrM != null) {
                val insns = getDialogsArrM.implementation!!.instructions.toList()
                val targetFields = setOf(dfDialogsField, dfDialogsOnlyField).filter { it.isNotEmpty() }.toSet()
                val matchIndices = insns.indices.filter { i ->
                    if (i + 1 >= insns.size || insns[i].opcode != Opcode.IGET_OBJECT) return@filter false
                    if (insns[i + 1].opcode != Opcode.RETURN_OBJECT) return@filter false
                    val fRef = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                    fRef != null && fRef.definingClass == dialogFilterType && fRef.name in targetFields
                }.reversed()
                // Stage 5.3.1: also collect normal MessagesController.getDialogs(I) return sites
                val getDialogsRetSites = mutableListOf<Pair<Int, Int>>() // (returnIdx, retReg)
                if (msgCtrlType.isNotEmpty() && msgGetDialogsMethod.isNotEmpty()) {
                    for (i in 0 until insns.size - 2) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference as? MethodReference
                        if (ref != null && ref.definingClass == msgCtrlType && ref.name == msgGetDialogsMethod
                            && ref.parameterTypes.size == 1 && ref.parameterTypes[0] == "I"
                            && insns[i + 1].opcode == Opcode.MOVE_RESULT_OBJECT
                            && insns[i + 2].opcode == Opcode.RETURN_OBJECT
                        ) {
                            val r = (insns[i + 2] as OneRegisterInstruction).registerA
                            getDialogsRetSites.add((i + 2) to r)
                        }
                    }
                }
                // Merge folder-return sites and getDialogs(I) return sites in strict descending index order
                val allSites = mutableListOf<Triple<Int, String, Int>>() // (idx, kind, reg)
                for (i in matchIndices) {
                    val iget = insns[i] as TwoRegisterInstruction
                    allSites.add(Triple(i, "folder", iget.registerB))
                }
                for ((retIdx, retReg) in getDialogsRetSites) {
                    allSites.add(Triple(retIdx, "main", retReg))
                }
                allSites.sortByDescending { it.first }
                for ((idx, kind, reg) in allSites) {
                    if (kind == "folder") {
                        val iget = insns[idx] as TwoRegisterInstruction
                        val retReg = iget.registerA
                        val lbl = "vg_orig_arch_dlgs_$idx"
                        getDialogsArrM.addInstructions(
                            idx + 1,
                            """
                            invoke-static/range {v$reg .. v$reg}, $CHAT_LIST_HELPER_CLASS->resolveVirtualArchiveDialogs(Ljava/lang/Object;)Ljava/util/ArrayList;
                            move-result-object v0
                            if-eqz v0, :$lbl
                            return-object v0
                            :$lbl
                            invoke-static {v$reg, v$retReg}, $CHAT_LIST_HELPER_CLASS->applyUnreadFirstForFilter(Ljava/lang/Object;Ljava/util/ArrayList;)Ljava/util/ArrayList;
                            move-result-object v$retReg
                            """.trimIndent(),
                        )
                    } else {
                        getDialogsArrM.addInstructions(
                            idx,
                            """
                            invoke-static/range {v$reg .. v$reg}, $CHAT_LIST_HELPER_CLASS->applyUnreadFirst(Ljava/util/ArrayList;)Ljava/util/ArrayList;
                            move-result-object v$reg
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        // 5b.9 Stage 5.2b: DialogsActivity$FilterTabsViewDelegate.onTabLongPressed(TabView)Z
        if (dialogsDef != null && filterTabsViewType.isNotEmpty() && itemOptClass.isNotEmpty() && itemOptShowMethod.isNotEmpty()) {
            val itemOptSmaliType = "L" + itemOptClass.replace('.', '/') + ";"
            val delegateIface = classDefByOrNull(filterTabsViewType)?.methods?.firstOrNull {
                it.name == "setDelegate" && it.parameters.size == 1
            }?.parameters?.get(0)?.type.orEmpty()
            if (delegateIface.isNotEmpty()) {
                var dlgDelegateDef2: ClassDef? = null
                classDefForEach { cls ->
                    if (dlgDelegateDef2 != null) return@classDefForEach
                    if (!cls.interfaces.contains(delegateIface)) return@classDefForEach
                    if (cls.fields.any { it.type == dialogsDef!!.type }) dlgDelegateDef2 = cls
                }
                if (dlgDelegateDef2 != null) {
                    val mutDel = mutableClassDefBy(dlgDelegateDef2!!)
                    val longPressM = mutDel.methods.firstOrNull { m ->
                        m.parameters.size == 1 && m.returnType == "Z" &&
                            m.implementation?.instructions?.any { insn ->
                                val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                                ref != null && ref.definingClass == itemOptSmaliType &&
                                    ref.name == itemOptShowMethod && ref.parameterTypes.isEmpty()
                            } == true
                    }
                    if (longPressM != null) {
                        longPressM.addInstructions(
                            0,
                            """
                            invoke-static/range {p0 .. p1}, $CHAT_LIST_HELPER_CLASS->handleVirtualArchiveLongPress(Ljava/lang/Object;Ljava/lang/Object;)Z
                            move-result v0
                            if-eqz v0, :vg_orig_tab_lp
                            const/4 v0, 0x1
                            return v0
                            :vg_orig_tab_lp
                            """.trimIndent(),
                        )
                    }
                }
            }
        }

        // 5b.10 Stage 5.2b: PrivacyUsersActivity (Blocked Users) -> "Unblock all" ActionBar button
        var privacyUsersDef: ClassDef? = null
        classDefForEach { cls ->
            if (privacyUsersDef != null) return@classDefForEach
            if (!cls.containsAllStrings("BlockedUsersCount")) return@classDefForEach
            val ctor = cls.methods.firstOrNull { m ->
                m.name == "<init>" && m.parameters.size == 2 && m.parameters[1].type == "Landroid/content/Context;"
            } ?: return@classDefForEach
            val cand = classDefByOrNull(ctor.parameters[0].type) ?: return@classDefForEach
            if (cand.superclass == baseFragmentType) {
                privacyUsersDef = cand
            }
        }
        if (privacyUsersDef != null) {
            val puCls = privacyUsersDef!!
            for (m in puCls.methods) {
                if (msgBlockedPeersField.isEmpty()) {
                    msgBlockedPeersField = m.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                        if (insn.opcode != Opcode.IGET_OBJECT) return@firstNotNullOfOrNull null
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        if (ref != null && ref.definingClass == msgCtrlType && ref.type.contains("LongSparseIntArray")) ref.name else null
                    }.orEmpty()
                }
                if (m.name == "createView" && m.parameters.size == 1 && m.parameters[0].type == "Landroid/content/Context;") {
                    privacyIsBlockedField = m.implementation?.instructions?.firstNotNullOfOrNull { insn ->
                        if (insn.opcode != Opcode.IGET_BOOLEAN) return@firstNotNullOfOrNull null
                        val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                        if (ref != null && ref.definingClass == puCls.type) ref.name else null
                    }.orEmpty()
                }
            }
            val mutPu = mutableClassDefBy(puCls)
            mutPu.methods.firstOrNull {
                it.name == "onResume" && it.parameters.isEmpty() && it.returnType == "V"
            }?.addInstructions(
                0,
                "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onBlockedUsersResumed(Ljava/lang/Object;)V",
            )
        }

        // 5b.11 Stage 5.2b part 2: Bottom Folder Tabs (DialogsActivity.p5, E2, N2 + DialogsRecyclerView.onMeasure)
        var dlgFilterTabsField = ""
        var dlgUpdateTabsPosMethod = ""
        var dlgUpdateListPaddingMethod = ""
        if (dialogsDef != null && filterTabsViewType.isNotEmpty()) {
            val mutDlg = mutableClassDefBy(dialogsDef!!)
            dlgFilterTabsField = dialogsDef!!.instanceFields.firstOrNull { f ->
                f.type == filterTabsViewType || classDefByOrNull(f.type)?.superclass == filterTabsViewType
            }?.name.orEmpty()

            val tabsPosM = mutDlg.methods.firstOrNull { m ->
                if (m.parameters.isNotEmpty() || m.returnType != "V") return@firstOrNull false
                val insns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                val has43 = insns.any {
                    val lit = (it as? NarrowLiteralInstruction)?.narrowLiteral
                    lit == 0x422c0000 || lit == 0x422c
                }
                val hasBanner = insns.any {
                    val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && ref.name == "getUnreadOnlyBannerHeight"
                }
                has43 && hasBanner
            }
            if (tabsPosM != null && dlgFilterTabsField.isNotEmpty()) {
                dlgUpdateTabsPosMethod = tabsPosM.name
                val insns = tabsPosM.implementation!!.instructions.toList()
                var setTyIdx = -1
                var mulOffsetIdx = -1
                for (i in insns.indices) {
                    val ref = (insns[i] as? ReferenceInstruction)?.reference
                    if (setTyIdx < 0 && insns[i].opcode == Opcode.IGET_OBJECT && ref is FieldReference &&
                        ref.definingClass == dialogsDef!!.type && ref.name == dlgFilterTabsField
                    ) {
                        for (j in (i + 1) until minOf(insns.size, i + 6)) {
                            val mRef = (insns[j] as? ReferenceInstruction)?.reference as? MethodReference
                            if (mRef != null && mRef.name == "setTranslationY" && mRef.parameterTypes == listOf("F")) {
                                setTyIdx = j
                                break
                            }
                        }
                    }
                    if (mulOffsetIdx < 0 && ref is MethodReference && ref.name == "getUnreadOnlyBannerHeight") {
                        for (j in (i + 1) until minOf(insns.size, i + 8)) {
                            if (insns[j].opcode == Opcode.MUL_FLOAT_2ADDR) {
                                mulOffsetIdx = j
                                break
                            }
                        }
                    }
                }
                if (mulOffsetIdx >= 0) {
                    val mulReg = (insns[mulOffsetIdx] as TwoRegisterInstruction).registerA
                    if (mulReg in 0..15) {
                        tabsPosM.addInstructions(
                            mulOffsetIdx + 1,
                            """
                            invoke-static {v$mulReg}, $CHAT_LIST_HELPER_CLASS->adjustTopTabsOffset(F)F
                            move-result v$mulReg
                            """.trimIndent(),
                        )
                    }
                }
                if (setTyIdx >= 0) {
                    tabsPosM.addInstructions(
                        setTyIdx + 1,
                        "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->syncFilterTabsBottomPosition(Ljava/lang/Object;)V",
                    )
                    val setTyInsn = insns[setTyIdx] as? FiveRegisterInstruction
                    if (setTyInsn != null && setTyInsn.registerC in 0..15 && setTyInsn.registerD in 0..15) {
                        val vReg = setTyInsn.registerC
                        val tyReg = setTyInsn.registerD
                        tabsPosM.addInstructions(
                            setTyIdx,
                            """
                            invoke-static {v$vReg, v$tyReg}, $CHAT_LIST_HELPER_CLASS->interceptFilterTabsTranslationY(Landroid/view/View;F)F
                            move-result v$tyReg
                            """.trimIndent(),
                        )
                    }
                }
            }

            val listBottomPadM = mutDlg.methods.firstOrNull { m ->
                if (m.parameters.isNotEmpty() || m.returnType != "I") return@firstOrNull false
                m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                    ref != null && ref.name == "getInputBubbleHeight"
                } == true
            }
            if (listBottomPadM != null) {
                val insns = listBottomPadM.implementation!!.instructions.toList()
                val lastRetIdx = insns.indices.lastOrNull { insns[it].opcode == Opcode.RETURN } ?: -1
                if (lastRetIdx >= 0) {
                    val retReg = (insns[lastRetIdx] as OneRegisterInstruction).registerA
                    val tmpReg = if (retReg == 0) 1 else 0
                    if (retReg in 0..15 && tmpReg in 0..15) {
                        listBottomPadM.addInstructions(
                            lastRetIdx,
                            """
                            invoke-static {}, $CHAT_LIST_HELPER_CLASS->getExtraBottomFoldersPadding()I
                            move-result v$tmpReg
                            add-int/2addr v$retReg, v$tmpReg
                            """.trimIndent(),
                        )
                    }
                }

                val updatePadM = mutDlg.methods.firstOrNull { m ->
                    if (m.parameters.isNotEmpty() || m.returnType != "V") return@firstOrNull false
                    val mInsns = m.implementation?.instructions?.toList() ?: return@firstOrNull false
                    val callsE2 = mInsns.any {
                        val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.definingClass == dialogsDef!!.type && ref.name == listBottomPadM.name && ref.parameterTypes.isEmpty()
                    }
                    val callsSetPad = mInsns.any {
                        val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.name == "setPadding" && ref.parameterTypes.size == 4
                    }
                    callsE2 && callsSetPad
                }
                if (updatePadM != null) {
                    dlgUpdateListPaddingMethod = updatePadM.name
                }

                var dlgRvDef: ClassDef? = null
                classDefForEach { cls ->
                    if (dlgRvDef != null) return@classDefForEach
                    val onMeas = cls.methods.firstOrNull {
                        it.name == "onMeasure" && it.parameters.size == 2 &&
                            it.parameters[0].type == "I" && it.parameters[1].type == "I"
                    } ?: return@classDefForEach
                    val mInsns = onMeas.implementation?.instructions?.toList() ?: return@classDefForEach
                    val hasBanner = mInsns.any {
                        val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.name == "getUnreadOnlyBannerHeight"
                    }
                    val callsE2 = mInsns.any {
                        val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                        ref != null && ref.definingClass == dialogsDef!!.type && ref.name == listBottomPadM.name
                    }
                    if (hasBanner && callsE2) {
                        dlgRvDef = cls
                    }
                }
                if (dlgRvDef != null) {
                    val mutRv = mutableClassDefBy(dlgRvDef!!)
                    val onMeas = mutRv.methods.firstOrNull {
                        it.name == "onMeasure" && it.parameters.size == 2
                    }
                    if (onMeas != null) {
                        val mInsns = onMeas.implementation!!.instructions.toList()
                        var f2iIdx = -1
                        for (i in mInsns.indices) {
                            val ref = (mInsns[i] as? ReferenceInstruction)?.reference as? MethodReference
                            if (ref != null && ref.name == "getUnreadOnlyBannerHeight") {
                                for (j in (i + 1) until minOf(mInsns.size, i + 8)) {
                                    if (mInsns[j].opcode == Opcode.FLOAT_TO_INT) {
                                        f2iIdx = j
                                        break
                                    }
                                }
                                break
                            }
                        }
                        if (f2iIdx >= 0) {
                            val padReg = (mInsns[f2iIdx] as TwoRegisterInstruction).registerA
                            if (padReg in 0..15) {
                                onMeas.addInstructions(
                                    f2iIdx + 1,
                                    """
                                    invoke-static {v$padReg}, $CHAT_LIST_HELPER_CLASS->adjustRecyclerTopTabsPadding(I)I
                                    move-result v$padReg
                                    """.trimIndent(),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5c. Stage 5.3.3: Floating frosted-glass Recent Chats button in ChatActivity
        var chatDialogIdField = ""
        var msgGetUserMethod = ""
        var msgGetChatMethod = ""
        var imgSetForUserOrChat = ""
        var imgDraw = ""
        var imgSetCoords = ""
        var imgAttach = ""
        var imgDetach = ""
        var imgClear = ""

        if (msgCtrlType.isNotEmpty()) {
            classDefByOrNull(msgCtrlType)?.methods?.forEach { m ->
                if (m.parameters.size == 1 && m.parameters[0].type == "Ljava/lang/Long;") {
                    val retCls = classDefByOrNull(m.returnType)
                    if (retCls != null) {
                        val fNames = retCls.fields.map { it.name }.toSet()
                        if (msgGetUserMethod.isEmpty() && "first_name" in fNames && "phone" in fNames) {
                            msgGetUserMethod = m.name
                        } else if (msgGetChatMethod.isEmpty() && "title" in fNames && "participants_count" in fNames) {
                            msgGetChatMethod = m.name
                        }
                    }
                }
            }
        }

        classDefByOrNull("Lorg/telegram/messenger/ImageReceiver;")?.let { irDef ->
            var attachFlagField = ""
            for (m in irDef.methods) {
                val pTypes = m.parameters.map { it.type }
                if (imgSetForUserOrChat.isEmpty() && pTypes == listOf("Lorg/telegram/tgnet/TLObject;", "Landroid/graphics/drawable/Drawable;", "Ljava/lang/Object;") && m.returnType == "V") {
                    imgSetForUserOrChat = m.name
                } else if (imgDraw.isEmpty() && pTypes == listOf("Landroid/graphics/Canvas;") && m.returnType == "Z") {
                    imgDraw = m.name
                } else if (imgSetCoords.isEmpty() && pTypes == listOf("F", "F", "F", "F") && m.returnType == "V") {
                    imgSetCoords = m.name
                } else if (imgClear.isEmpty() && pTypes.isEmpty() && m.returnType == "V") {
                    val mInsns = m.implementation?.instructions?.toList() ?: continue
                    if (mInsns.size in 4..14) {
                        val callsCancel = mInsns.any {
                            val ref = (it as? ReferenceInstruction)?.reference as? MethodReference
                            ref != null && ref.parameterTypes.size == 2 &&
                                ref.parameterTypes[0] == "Lorg/telegram/messenger/ImageReceiver;" &&
                                ref.parameterTypes[1] == "Z" && ref.returnType == "V"
                        }
                        if (callsCancel) imgClear = m.name
                    }
                }
            }
            for (m in irDef.methods) {
                if (m.parameters.isEmpty() && m.returnType == "Z") {
                    val mInsns = m.implementation?.instructions?.toList() ?: continue
                    if (mInsns.size > 15 && mInsns[0].opcode == Opcode.IGET_BOOLEAN) {
                        val fRef = (mInsns[0] as? ReferenceInstruction)?.reference as? FieldReference
                        if (fRef != null && fRef.definingClass == irDef.type) {
                            val writesSame = mInsns.take(10).any {
                                it.opcode == Opcode.IPUT_BOOLEAN &&
                                    ((it as? ReferenceInstruction)?.reference as? FieldReference)?.name == fRef.name
                            }
                            if (writesSame) {
                                imgAttach = m.name
                                attachFlagField = fRef.name
                                break
                            }
                        }
                    }
                }
            }
            if (attachFlagField.isNotEmpty()) {
                for (m in irDef.methods) {
                    if (m.parameters.isEmpty() && m.returnType == "V") {
                        val mInsns = m.implementation?.instructions?.toList() ?: continue
                        if (mInsns.size > 15 && mInsns[0].opcode == Opcode.IGET_BOOLEAN) {
                            val fRef = (mInsns[0] as? ReferenceInstruction)?.reference as? FieldReference
                            if (fRef != null && fRef.definingClass == irDef.type && fRef.name == attachFlagField) {
                                imgDetach = m.name
                                break
                            }
                        }
                    }
                }
            }
        }

        if (chatActivityType != null) {
            val chatDef = classDefByOrNull(chatActivityType!!)
            if (chatDef != null) {
                val mutChat = mutableClassDefBy(chatDef)
                // Resolve dialog_id field structurally from onFragmentCreate()Z (iput-wide right after neg-long)
                val onCreateM = mutChat.methods.firstOrNull {
                    it.name == "onFragmentCreate" && it.parameters.isEmpty() && it.returnType == "Z"
                }
                if (onCreateM?.implementation != null) {
                    val insns = onCreateM.implementation!!.instructions.toList()
                    for (i in 0 until insns.size - 1) {
                        if (insns[i].opcode == Opcode.NEG_LONG) {
                            for (j in (i + 1) until minOf(insns.size, i + 4)) {
                                if (insns[j].opcode == Opcode.IPUT_WIDE) {
                                    val fRef = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (fRef != null && fRef.definingClass == chatActivityType && fRef.type == "J") {
                                        chatDialogIdField = fRef.name
                                        break
                                    }
                                }
                            }
                            if (chatDialogIdField.isNotEmpty()) break
                        }
                    }
                }

                // Hook ChatActivity.createView(Context)View right before return-object
                val createViewM = mutChat.methods.firstOrNull {
                    it.name == "createView" && it.parameters.size == 1 &&
                        it.parameters[0].type == "Landroid/content/Context;" &&
                        it.returnType == "Landroid/view/View;"
                }
                if (createViewM?.implementation != null) {
                    val insns = createViewM.implementation!!.instructions.toList()
                    val retIdx = insns.indexOfLast { it.opcode == Opcode.RETURN_OBJECT }
                    if (retIdx > 0) {
                        for (k in retIdx - 1 downTo maxOf(0, retIdx - 8)) {
                            if (insns[k].opcode == Opcode.IGET_OBJECT) {
                                val iget = insns[k] as TwoRegisterInstruction
                                val fRef = (insns[k] as? ReferenceInstruction)?.reference as? FieldReference
                                if (fRef != null && fRef.name == "fragmentView") {
                                    val thisReg = iget.registerB
                                    val viewReg = iget.registerA
                                    if (thisReg in 0..15 && viewReg in 0..15) {
                                        createViewM.addInstructions(
                                            retIdx,
                                            "invoke-static {v$thisReg, v$viewReg}, $RECENT_CHATS_HELPER_CLASS->onChatCreated(Ljava/lang/Object;Landroid/view/View;)V",
                                        )
                                    }
                                    break
                                }
                            }
                        }
                    }
                }

                // Hook ChatActivity.onResume()V right after invoke-super
                val onResumeM = mutChat.methods.firstOrNull {
                    it.name == "onResume" && it.parameters.isEmpty() && it.returnType == "V"
                }
                if (onResumeM?.implementation != null) {
                    val insns = onResumeM.implementation!!.instructions.toList()
                    val superIdx = insns.indexOfFirst { it.opcode == Opcode.INVOKE_SUPER }
                    if (superIdx >= 0) {
                        onResumeM.addInstructions(
                            superIdx + 1,
                            "invoke-static/range {p0 .. p0}, $RECENT_CHATS_HELPER_CLASS->onChatResumed(Ljava/lang/Object;)V",
                        )
                    }
                }
            }
        }


        // 5c. Blank Channel Preview Self-Heal + [DialogPreviewDiag]:
        //     Resolve DialogCell (Lmc3;) fields & buildLayout()V + MessagesController.loadUnknownDialog(InputPeer, J)V.
        var mcGetInstanceMethod = ""
        var mcGetInputPeerMethod = ""
        var mcLoadUnknownDialogMethod = ""
        var mcGetDialogMethod = ""
        if (msgCtrlType.isNotEmpty()) {
            classDefByOrNull(msgCtrlType)?.let { mcCls ->
                mcGetInstanceMethod = mcCls.methods.firstOrNull { m ->
                    (m.accessFlags and 0x8) != 0 &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "I" &&
                        m.returnType == msgCtrlType
                }?.name.orEmpty()
                val loadUnknownM = mcCls.methods.firstOrNull { m ->
                    m.parameters.size == 2 &&
                        m.parameters[0].type.startsWith("L") &&
                        m.parameters[1].type == "J" &&
                        m.returnType == "V" &&
                        m.implementation?.instructions?.any { insn ->
                            ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "load unknown dialog "
                        } == true
                }
                if (loadUnknownM != null) {
                    mcLoadUnknownDialogMethod = loadUnknownM.name
                    val inputPeerType = loadUnknownM.parameters[0].type
                    mcGetInputPeerMethod = mcCls.methods.firstOrNull { m ->
                        m.parameters.size == 1 &&
                            m.parameters[0].type == "J" &&
                            m.returnType == inputPeerType
                    }?.name.orEmpty()
                }
                mcGetDialogMethod = mcCls.methods.firstOrNull { m ->
                    (m.accessFlags and 0x8) == 0 &&
                        m.parameters.size == 1 &&
                        m.parameters[0].type == "J" &&
                        m.returnType.startsWith("L") &&
                        classDefByOrNull(m.returnType)?.let { retCls ->
                            val fNames = retCls.fields.map { it.name }.toSet()
                            "top_message" in fNames && "unread_count" in fNames
                        } == true
                }?.name.orEmpty()
            }
        }

        var dcAccountField = ""
        var dcDialogIdField = ""
        var dcFolderIdField = ""
        var dcTopicIdField = ""
        var dcLastDateField = ""
        var dcMessageField = ""
        var dcMsgLayoutField = ""
        var dialogCellType: String? = null
        classDefForEach { cls ->
            if (dialogCellType != null) return@classDefForEach
            val hasGetMsgName = cls.methods.any { it.name == "getMessageNameString" && it.parameters.isEmpty() && it.returnType == "Ljava/lang/String;" }
            val hasGetDlgId = cls.methods.any { it.name == "getDialogId" && it.parameters.isEmpty() && it.returnType == "J" }
            val hasGetMsg = cls.methods.any { it.name == "getMessage" && it.parameters.isEmpty() && it.returnType.startsWith("L") }
            if (hasGetMsgName && hasGetDlgId && hasGetMsg) {
                dialogCellType = cls.type
            }
        }

        if (dialogCellType != null) {
            val mutDc = mutableClassDefBy(dialogCellType!!)
            mutDc.methods.firstOrNull { it.name == "getDialogId" && it.parameters.isEmpty() }?.implementation?.instructions?.forEach { insn ->
                if (dcDialogIdField.isEmpty() && insn.opcode == Opcode.IGET_WIDE) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == dialogCellType && ref.type == "J") {
                        dcDialogIdField = ref.name
                    }
                }
            }
            mutDc.methods.firstOrNull { it.name == "getMessage" && it.parameters.isEmpty() }?.implementation?.instructions?.forEach { insn ->
                if (dcMessageField.isEmpty() && insn.opcode == Opcode.IGET_OBJECT) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == dialogCellType) {
                        dcMessageField = ref.name
                    }
                }
            }
            mutDc.methods.firstOrNull { it.name == "getMessageNameString" && it.parameters.isEmpty() }?.implementation?.instructions?.forEach { insn ->
                if (dcAccountField.isEmpty() && insn.opcode == Opcode.IGET) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == dialogCellType && ref.type == "I") {
                        dcAccountField = ref.name
                    }
                }
            }
            mutDc.methods.firstOrNull { it.name == "onPopulateAccessibilityEvent" }?.implementation?.instructions?.forEach { insn ->
                if (dcMsgLayoutField.isEmpty() && insn.opcode == Opcode.IGET_OBJECT) {
                    val ref = (insn as? ReferenceInstruction)?.reference as? FieldReference
                    if (ref != null && ref.definingClass == dialogCellType && ref.type == "Landroid/text/StaticLayout;") {
                        dcMsgLayoutField = ref.name
                    }
                }
            }
            // Resolve lastMessageDate (U0:I) written right after reading dialog.last_message_date
            for (m in mutDc.methods) {
                if (dcLastDateField.isNotEmpty()) break
                val insns = m.implementation?.instructions?.toList() ?: continue
                for (i in 0 until insns.size - 1) {
                    if (insns[i].opcode == Opcode.IGET) {
                        val ref = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                        if (ref?.name == "last_message_date" && ref.type == "I") {
                            for (j in i + 1..minOf(insns.size - 1, i + 3)) {
                                if (insns[j].opcode == Opcode.IPUT) {
                                    val wRef = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference
                                    if (wRef != null && wRef.definingClass == dialogCellType && wRef.type == "I") {
                                        dcLastDateField = wRef.name
                                        break
                                    }
                                }
                            }
                            if (dcLastDateField.isNotEmpty()) break
                        }
                    }
                }
            }
            // Locate buildLayout()V (largest ()V method referencing TextUtils.ellipsize)
            val buildLayoutM = mutDc.methods
                .filter { m ->
                    m.parameters.isEmpty() && m.returnType == "V" && (m.implementation?.instructions?.count() ?: 0) >= 500 &&
                        m.implementation?.instructions?.any { insn ->
                            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
                            ref?.definingClass == "Landroid/text/TextUtils;" && ref.name == "ellipsize"
                        } == true
                }
                .maxByOrNull { it.implementation?.instructions?.count() ?: 0 }
            if (buildLayoutM != null) {
                val insns = buildLayoutM.implementation!!.instructions.toList()
                // Resolve topicId (N0:J) & folderId (M0:I) right after `if-nez i1` in buildLayout
                if (dcMessageField.isNotEmpty()) {
                    for (i in 0 until insns.size - 15) {
                        if (insns[i].opcode == Opcode.IGET_OBJECT) {
                            val ref = (insns[i] as? ReferenceInstruction)?.reference as? FieldReference
                            if (ref?.definingClass == dialogCellType && ref.name == dcMessageField) {
                                var foundIfNez = false
                                for (j in i + 1..minOf(insns.size - 1, i + 4)) {
                                    if (insns[j].opcode == Opcode.IF_NEZ) {
                                        foundIfNez = true
                                        break
                                    }
                                }
                                if (foundIfNez) {
                                    var tField = ""
                                    var fField = ""
                                    for (j in i + 2..minOf(insns.size - 1, i + 25)) {
                                        val jRef = (insns[j] as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                                        if (jRef.definingClass != dialogCellType) continue
                                        if (tField.isEmpty() && insns[j].opcode == Opcode.IGET_WIDE && jRef.type == "J") {
                                            tField = jRef.name
                                        } else if (tField.isNotEmpty() && fField.isEmpty() && insns[j].opcode == Opcode.IGET && jRef.type == "I") {
                                            fField = jRef.name
                                            break
                                        }
                                    }
                                    if (tField.isNotEmpty() && fField.isNotEmpty()) {
                                        dcTopicIdField = tField
                                        dcFolderIdField = fField
                                        break
                                    }
                                }
                            }
                        }
                    }
                }
                val lastRetIdx = insns.indexOfLast { it.opcode == Opcode.RETURN_VOID }
                if (lastRetIdx >= 0) {
                    buildLayoutM.addInstructions(
                        lastRetIdx,
                        "invoke-static/range {p0 .. p0}, $CHAT_LIST_HELPER_CLASS->onDialogCellLayoutBuilt(Ljava/lang/Object;)V",
                    )
                }
            }
        }
        val dialogPreviewMeta = "${msgCtrlType.toJavaClassName()}|$mcGetInstanceMethod|$mcGetInputPeerMethod|$mcLoadUnknownDialogMethod|$dcAccountField|$dcDialogIdField|$dcFolderIdField|$dcTopicIdField|$dcLastDateField|$dcMessageField|$dcMsgLayoutField|$mcGetDialogMethod"

        // 6. Register patch presence in ApplicationLoader.onCreate()V (0 registers touched)
        //    and embed resolved R8 metadata directly in VortexGramChatList meta getters.
        val appLoaderDef = findApplicationLoaderDef()
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $CHAT_LIST_HELPER_CLASS->markChatListPatched()V",
        )

        val mtMeta = "$mtWrapperField|$mtLayoutField|$mtTabsArrayField|$mtSetVisibleMethod|$mtHasNewsField|$mtHasCallsField|$mtNewsFragClass|$mtSettingsFragClass|$mtAccountSwitcherMethod|$mtFadeViewField|$mtIsVisibleMethod"
        val dlgMeta = "$dlgDownloadsItemField|$dlgOverflowItemField|$dlgFabField|$dlListField|$dlSparseField|$itemOptAddMethod|$itemOptDividerMethod|$itemOptShowMethod|${chatActivityType?.toJavaClassName().orEmpty()}|$dlCancelMethod|$itemOptClass|$itemOptFactoryMethod|$dlMsgFileNameMethod|$dlFileLoaderIsLoadingMethod|$dlgStoriesFabField|$dlgStoriesVisMethod"
        classDefByOrNull(CHAT_LIST_HELPER_CLASS)?.let { helperDef ->
            val mutHelper = mutableClassDefBy(helperDef)
            mutHelper.methods.firstOrNull {
                it.name == "getMainTabsMeta" && it.parameters.isEmpty() && it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                const-string v0, "$mtMeta"
                return-object v0
                """.trimIndent(),
            )
            mutHelper.methods.firstOrNull {
                it.name == "getDialogsMeta" && it.parameters.isEmpty() && it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                const-string v0, "$dlgMeta"
                return-object v0
                """.trimIndent(),
            )
            val foldersMeta = "${msgCtrlType.toJavaClassName()}|$msgGetFiltersMethod|$msgGetDialogsMethod|$msgIsMutedMethod|$dfIdField|$dfNameField|$dfOrderField|$dfDialogsField|$dlgUpdateTabsMethod|$dlgScrollToFilterMethod|$delegateDialogsField|$dfIncludesDialogMethod|$dfUnreadCountField|${dialogFilterType.toJavaClassName()}|$dfFlagsField|$msgMarkDialogAsReadMethod|$msgMarkMentionsReadMethod|$msgMarkDialogUnreadMethod|$msgLoadDialogsMethod|$msgUnblockPeerMethod|$msgBlockedPeersField|$msgLoadRemoteFiltersMethod|$privacyIsBlockedField|$dfDialogsOnlyField|$dlgFilterTabsField|$dlgUpdateTabsPosMethod|$dlgUpdateListPaddingMethod|${tlUpdateDialogFilterType.toJavaClassName()}|${tlDialogFilterTlType.toJavaClassName()}"
            mutHelper.methods.firstOrNull {
                it.name == "getFoldersMeta" && it.parameters.isEmpty() && it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                const-string v0, "$foldersMeta"
                return-object v0
                """.trimIndent(),
            )
            mutHelper.methods.firstOrNull {
                it.name == "getDialogPreviewMeta" && it.parameters.isEmpty() && it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                const-string v0, "$dialogPreviewMeta"
                return-object v0
                """.trimIndent(),
            )
        }

        val recentMeta = "${chatActivityType?.toJavaClassName().orEmpty()}|$chatDialogIdField|$msgGetDialogsMethod|$msgIsMutedMethod|$msgGetUserMethod|$msgGetChatMethod|$imgSetForUserOrChat|$imgDraw|$imgSetCoords|$imgAttach|$imgDetach|$imgClear"
        classDefByOrNull(RECENT_CHATS_HELPER_CLASS)?.let { rcDef ->
            val mutRc = mutableClassDefBy(rcDef)
            mutRc.methods.firstOrNull {
                it.name == "getRecentMeta" && it.parameters.isEmpty() && it.returnType == "Ljava/lang/String;"
            }?.addInstructions(
                0,
                """
                const-string v0, "$recentMeta"
                return-object v0
                """.trimIndent(),
            )
        }
    }
}
