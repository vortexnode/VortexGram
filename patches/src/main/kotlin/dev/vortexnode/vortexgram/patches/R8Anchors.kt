package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * R8-resilient structural resolvers for core Telegram classes.
 * Relies strictly on AndroidManifest / JNI un-obfuscated anchors and preserved getters.
 */
internal fun BytecodePatchContext.findApplicationLoaderDef(): ClassDef {
    val implSuper = classDefByOrNull("Lorg/telegram/messenger/ApplicationLoaderImpl;")?.superclass
    if (implSuper != null && implSuper != "Ljava/lang/Object;" && implSuper != "Landroid/app/Application;") {
        classDefByOrNull(implSuper)?.let { return it }
    }
    classDefByOrNull("Lorg/telegram/messenger/ApplicationLoader;")?.let { return it }
    var found: ClassDef? = null
    classDefForEach { cls ->
        if (found != null) return@classDefForEach
        if (cls.superclass == "Landroid/app/Application;" &&
            cls.type.startsWith("Lorg/telegram/messenger/") &&
            cls.methods.any { it.name == "onCreate" && it.parameters.isEmpty() && it.returnType == "V" }
        ) {
            found = cls
        }
    }
    return found ?: error("ApplicationLoader class not found")
}

internal fun BytecodePatchContext.findBaseFragmentType(): String {
    val launchDef = classDefByOrNull("Lorg/telegram/ui/LaunchActivity;")
    if (launchDef != null) {
        for (m in launchDef.methods) {
            if (m.parameters.isEmpty() && m.returnType.startsWith("L")) {
                val callsSafe = m.implementation?.instructions?.any { insn ->
                    val ref = (insn as? ReferenceInstruction)?.reference
                    ref is MethodReference && ref.name == "getSafeLastFragment"
                } == true
                if (callsSafe) return m.returnType
            }
        }
    }
    var found: String? = null
    classDefForEach { cls ->
        if (found != null) return@classDefForEach
        val hasParentAct = cls.methods.any {
            it.name == "getParentActivity" && it.parameters.isEmpty() && it.returnType == "Landroid/app/Activity;"
        }
        val hasCurAcc = cls.methods.any {
            it.name == "getCurrentAccount" && it.parameters.isEmpty() && it.returnType == "I"
        }
        val hasMsgCtrl = cls.methods.any {
            it.name == "getMessagesController" && it.parameters.isEmpty() && it.returnType.startsWith("L")
        }
        if (hasParentAct && hasCurAcc && hasMsgCtrl) {
            found = cls.type
        }
    }
    return found ?: error("BaseFragment class not found")
}

internal fun BytecodePatchContext.findBaseControllerType(): String {
    val connSuper = classDefByOrNull("Lorg/telegram/tgnet/ConnectionsManager;")?.superclass
    if (connSuper != null && connSuper != "Ljava/lang/Object;") {
        return connSuper
    }
    error("BaseController class not found via ConnectionsManager")
}

internal fun BytecodePatchContext.findControllerType(getterName: String): String {
    val baseCtrlDef = classDefByOrNull(findBaseControllerType())
    val fromCtrl = baseCtrlDef?.methods?.firstOrNull {
        it.name == getterName && it.parameters.isEmpty() && it.returnType.startsWith("L")
    }?.returnType
    if (fromCtrl != null) return fromCtrl
    val baseFragDef = classDefByOrNull(findBaseFragmentType())
    val fromFrag = baseFragDef?.methods?.firstOrNull {
        it.name == getterName && it.parameters.isEmpty() && it.returnType.startsWith("L")
    }?.returnType
    return fromFrag ?: error("Controller type not found for getter $getterName")
}
