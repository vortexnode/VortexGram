package dev.vortexnode.vortexgram.patches

import app.morphe.patcher.patch.BytecodePatchContext
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.MethodReference

/**
 * R8-resilient structural resolvers for core Telegram classes and repackaged TL objects/methods.
 * Relies strictly on AndroidManifest / JNI un-obfuscated anchors, preserved getters,
 * unobfuscated TL field names, and 32-bit MTProto constructor constants.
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

/**
 * Resolves a Telegram TLObject / TLMethod class even when R8 repackages it out of org.telegram.tgnet.
 * Checks the canonical descriptor first, then matches by superclass, preserved TL field names,
 * excluded fields, and/or 32-bit MTProto constructor constant.
 */
internal fun BytecodePatchContext.findTlClassOrNull(
    originalType: String,
    requiredSuper: String? = null,
    requiredFields: Set<String> = emptySet(),
    excludedFields: Set<String> = emptySet(),
    ctorConst: Int? = null,
): String? {
    if (classDefByOrNull(originalType) != null) return originalType
    var found: String? = null
    classDefForEach { cls ->
        if (found != null) return@classDefForEach
        if (requiredSuper != null && cls.superclass != requiredSuper) return@classDefForEach
        if (requiredFields.isNotEmpty() || excludedFields.isNotEmpty()) {
            val fieldNames = cls.fields.mapTo(HashSet()) { it.name }
            if (requiredFields.isNotEmpty() && !fieldNames.containsAll(requiredFields)) return@classDefForEach
            if (excludedFields.isNotEmpty() && excludedFields.any { it in fieldNames }) return@classDefForEach
        }
        if (ctorConst != null) {
            val hasCtor = cls.methods.any { m ->
                m.implementation?.instructions?.any { insn ->
                    (insn as? NarrowLiteralInstruction)?.narrowLiteral == ctorConst
                } == true
            }
            if (!hasCtor) return@classDefForEach
        }
        found = cls.type
    }
    return found
}

internal fun BytecodePatchContext.findTlClass(
    originalType: String,
    requiredSuper: String? = null,
    requiredFields: Set<String> = emptySet(),
    excludedFields: Set<String> = emptySet(),
    ctorConst: Int? = null,
): String = findTlClassOrNull(originalType, requiredSuper, requiredFields, excludedFields, ctorConst)
    ?: originalType

private const val TL_OBJECT = "Lorg/telegram/tgnet/TLObject;"
private const val TL_METHOD = "Lorg/telegram/tgnet/TLMethod;"

internal fun BytecodePatchContext.findTlUserType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$User;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("first_name", "last_name", "username", "phone", "premium", "bot", "self"),
)

internal fun BytecodePatchContext.findTlUserFullType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$UserFull;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("about", "blocked", "common_chats_count", "can_pin_message"),
)

internal fun BytecodePatchContext.findTlChatType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$Chat;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("title", "noforwards", "megagroup", "broadcast"),
)

internal fun BytecodePatchContext.findTlDialogType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$Dialog;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("unread_count", "top_message", "folder_id", "notify_settings", "unread_mark"),
)

internal fun BytecodePatchContext.findTlWebPageType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$WebPage;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("url", "display_url", "site_name", "embed_url"),
)

internal fun BytecodePatchContext.findTlInputFileType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$InputFile;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("id", "parts", "name", "md5_checksum"),
    excludedFields = setOf("key_fingerprint"),
)

internal fun BytecodePatchContext.findTlInputEncryptedFileType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$InputEncryptedFile;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("id", "parts", "key_fingerprint"),
    excludedFields = setOf("name"),
)

internal fun BytecodePatchContext.findTlMessageFwdHeaderType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$MessageFwdHeader;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("from_name", "channel_post", "post_author", "saved_from_msg_id"),
)

internal fun BytecodePatchContext.findTlGameType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_game;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("short_name", "title", "description", "photo"),
    ctorConst = 0xbdf9653b.toInt(),
)

internal fun BytecodePatchContext.findTlCodeSettingsType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_codeSettings;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("allow_flashcall", "current_number", "allow_app_hash"),
)

internal fun BytecodePatchContext.findTlExportedMessageLinkType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_exportedMessageLink;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf("link", "html"),
    ctorConst = 0x5dab1af4,
)

internal fun BytecodePatchContext.findTlDialogFilterBaseType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$DialogFilter;",
    requiredSuper = TL_OBJECT,
    requiredFields = setOf(
        "contacts", "non_contacts", "groups", "broadcasts", "bots",
        "exclude_muted", "exclude_read", "exclude_archived",
    ),
)

internal fun BytecodePatchContext.findTlDialogFilterType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_dialogFilter;",
    requiredSuper = findTlDialogFilterBaseType(),
    ctorConst = 0xaa472651.toInt(),
)

internal fun BytecodePatchContext.findTlDialogFilterChatlistType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_dialogFilterChatlist;",
    requiredSuper = findTlDialogFilterBaseType(),
    ctorConst = 0x96537bd7.toInt(),
)

internal fun BytecodePatchContext.findTlUpdateDialogFilterType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_updateDialogFilter;",
    requiredSuper = TL_METHOD,
    requiredFields = setOf("filter", "id"),
    ctorConst = 0x1ad4a04a,
)

internal fun BytecodePatchContext.findTlUpdateDialogFiltersOrderType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_updateDialogFiltersOrder;",
    requiredSuper = TL_METHOD,
    requiredFields = setOf("order"),
    ctorConst = 0xc563c1e4.toInt(),
)

internal fun BytecodePatchContext.findTlForwardMessagesType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_forwardMessages;",
    requiredSuper = TL_METHOD,
    requiredFields = setOf("drop_author", "drop_media_captions", "from_peer", "to_peer"),
)

internal fun BytecodePatchContext.findTlGetSponsoredMessagesType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_getSponsoredMessages;",
    requiredSuper = TL_METHOD,
    ctorConst = 0x3d6ce850,
)

internal fun BytecodePatchContext.findTlSendScreenshotNotificationType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_sendScreenshotNotification;",
    requiredSuper = TL_METHOD,
    ctorConst = 0xa1405817.toInt(),
)

internal fun BytecodePatchContext.findTlTranslateTextType(): String =
    findTlClassOrNull(
        "Lorg/telegram/tgnet/TLRPC\$TL_messages_translateText;",
        requiredSuper = TL_METHOD,
        requiredFields = setOf("to_lang", "peer", "text"),
        ctorConst = 0xf635d2ef.toInt(),
    ) ?: findTlClass(
        "Lorg/telegram/tgnet/TLRPC\$TL_messages_translateText;",
        requiredSuper = TL_METHOD,
        requiredFields = setOf("to_lang", "peer", "text"),
    )

internal fun BytecodePatchContext.findTlReadMentionsType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_readMentions;",
    requiredSuper = TL_METHOD,
    ctorConst = 0x36e5bf4d,
)

internal fun BytecodePatchContext.findTlMarkDialogUnreadType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_markDialogUnread;",
    requiredSuper = TL_METHOD,
    requiredFields = setOf("unread", "peer", "parent_peer"),
)

internal fun BytecodePatchContext.findTlGetDialogsType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_getDialogs;",
    requiredSuper = TL_METHOD,
    requiredFields = setOf("offset_date", "offset_id", "offset_peer", "limit", "hash"),
    ctorConst = 0xa0f4cb4f.toInt(),
)

internal fun BytecodePatchContext.findTlContactsUnblockType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_contacts_unblock;",
    requiredSuper = TL_METHOD,
    ctorConst = 0xb550d328.toInt(),
)

internal fun BytecodePatchContext.findTlContactsGetSponsoredPeersType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_contacts_getSponsoredPeers;",
    requiredSuper = TL_METHOD,
    ctorConst = 0xb6c8c393.toInt(),
)

internal fun BytecodePatchContext.findTlGetChannelRecommendationsType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_channels_getChannelRecommendations;",
    requiredSuper = TL_METHOD,
    ctorConst = 0x25a71742,
)

internal fun BytecodePatchContext.findTlGetAppUpdateType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_help_getAppUpdate;",
    requiredSuper = TL_METHOD,
    ctorConst = 0x522d5a7d,
)

internal fun BytecodePatchContext.findTlSaveAppLogType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_help_saveAppLog;",
    requiredSuper = TL_METHOD,
    ctorConst = 0x6f02f748,
)

internal fun BytecodePatchContext.findTlGetPopularAppBotsType(): String = findTlClass(
    "Lorg/telegram/tgnet/tl/TL_bots\$getPopularAppBots;",
    requiredSuper = TL_METHOD,
    ctorConst = 0xc2510192.toInt(),
)

internal fun BytecodePatchContext.findTlUpdateDeleteMessagesType(): String = findTlClass(
    "Lorg/telegram/tgnet/tl/TL_update\$TL_updateDeleteMessages;",
    requiredFields = setOf("messages", "pts", "pts_count"),
    excludedFields = setOf("channel_id"),
    ctorConst = 0xa20db0e5.toInt(),
)

internal fun BytecodePatchContext.findTlUpdateDeleteChannelMessagesType(): String = findTlClass(
    "Lorg/telegram/tgnet/tl/TL_update\$TL_updateDeleteChannelMessages;",
    requiredFields = setOf("channel_id", "messages", "pts", "pts_count"),
    ctorConst = 0xc32d5b12.toInt(),
)

internal fun BytecodePatchContext.findTlGetDialogFiltersHolderType(): String = findTlClass(
    "Lorg/telegram/tgnet/TLRPC\$TL_messages_getDialogFilters;",
    requiredSuper = TL_METHOD,
    ctorConst = 0x2ad93719, // TL_messages_dialogFilters response ctor in deserializeResponseT
)
