package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.bytecodePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference

private const val CHAT_LIST_HELPER_CLASS = "Ldev/vortexnode/vortexgram/extension/VortexGramChatList;"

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
        "• Customizable bottom bar tabs (keep both News and Contacts visible together)\n" +
        "• Quick long-tap menus on Chats & Settings bottom bar tabs\n" +
        "• Option to hide the floating New Chat button (FAB)",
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
        }

        // 5. Resolve DialogsActivity metadata and hook lifecycle, Downloads, FAB, and 3-dots menu
        var dlgDownloadsItemField = ""
        var dlgOverflowItemField = ""
        var dlgFabField = ""
        var dlListField = ""
        var dlSparseField = ""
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
                    if (dlgFabField.isNotEmpty()) break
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
                        if (has2ArgContextCtor) {
                            dlgFabField = fRef.name
                            break
                        }
                    }
                }
            }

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

        // 6. Register patch presence in ApplicationLoader.onCreate()V (0 registers touched)
        //    and embed resolved R8 metadata directly in VortexGramChatList meta getters.
        val appLoaderDef = findApplicationLoaderDef()
        mutableClassDefBy(appLoaderDef).methods.firstOrNull {
            it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V"
        }?.addInstructions(
            0,
            "invoke-static {}, $CHAT_LIST_HELPER_CLASS->markChatListPatched()V",
        )

        val mtMeta = "$mtWrapperField|$mtLayoutField|$mtTabsArrayField|$mtSetVisibleMethod|$mtHasNewsField|$mtHasCallsField|$mtNewsFragClass|$mtSettingsFragClass|$mtAccountSwitcherMethod|$mtFadeViewField"
        val dlgMeta = "$dlgDownloadsItemField|$dlgOverflowItemField|$dlgFabField|$dlListField|$dlSparseField|$itemOptAddMethod|$itemOptDividerMethod|$itemOptShowMethod|${chatActivityType?.toJavaClassName().orEmpty()}|$dlCancelMethod|$itemOptClass|$itemOptFactoryMethod"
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
        }
    }
}
