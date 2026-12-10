package com.mrboomdev.scrollix.data.whatsapp.network

/**
 * `ClientPayload`, the login message encrypted into `ClientFinish`.
 *
 * Field numbers are from the APK's generated `ClientPayload` class
 * (`X.C1k5`); only the fields a login actually needs are exposed. A phone
 * number login sets [username]; an attempt without one is rejected by the
 * server with a `<failure>` node.
 */
internal data class WaClientPayload(
    val username: Long? = null,
    val passive: Boolean = false,
    val pushName: String? = null,
    val userAgent: WaUserAgent? = null,
    val webInfo: WaWebInfo? = null,
    val devicePairingData: WaDevicePairingData? = null,
    val device: Int? = null,
    val shortConnect: Boolean = false,
    val connectType: Int? = null,
    val connectReason: Int? = null
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter(192)
        username?.let { writer.varint(UsernameField, it) }
        if (passive) writer.bool(PassiveField, true)
        userAgent?.let { writer.message(UserAgentField, it.encode()) }
        webInfo?.let { writer.message(WebInfoField, it.encode()) }
        pushName?.let { writer.string(PushNameField, it) }
        if (shortConnect) writer.bool(ShortConnectField, true)
        connectType?.let { writer.varint(ConnectTypeField, it.toLong()) }
        connectReason?.let { writer.varint(ConnectReasonField, it.toLong()) }
        device?.let { writer.varint(DeviceField, it.toLong()) }
        devicePairingData?.let { writer.message(DevicePairingField, it.encode()) }
        return writer.toByteArray()
    }

    companion object {
        private const val UsernameField = 1
        private const val PassiveField = 3
        private const val UserAgentField = 5
        private const val WebInfoField = 6
        private const val PushNameField = 7
        private const val ShortConnectField = 10
        private const val ConnectTypeField = 12
        private const val ConnectReasonField = 13
        private const val DeviceField = 18
        private const val DevicePairingField = 19
    }
}

/** `UserAgent` (`X.C1kV`), field numbers verified against the APK. */
internal data class WaUserAgent(
    val platform: WaPlatform,
    val appVersion: WaAppVersion,
    val osVersion: String,
    val manufacturer: String,
    val device: String,
    val osBuildNumber: String = "",
    val phoneId: String = "",
    val mcc: String = "",
    val mnc: String = "",
    val localeLanguage: String = "en",
    val localeCountry: String = "US",
    val deviceBoard: String = "",
    val releaseChannel: Int = 0,
    val deviceType: Int? = null
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter(160)
        writer.varint(PlatformField, platform.code.toLong())
        writer.message(AppVersionField, appVersion.encode())
        if (mcc.isNotEmpty()) writer.string(MccField, mcc)
        if (mnc.isNotEmpty()) writer.string(MncField, mnc)
        writer.string(OsVersionField, osVersion)
        writer.string(ManufacturerField, manufacturer)
        writer.string(DeviceField, device)
        if (osBuildNumber.isNotEmpty()) writer.string(OsBuildField, osBuildNumber)
        if (phoneId.isNotEmpty()) writer.string(PhoneIdField, phoneId)
        writer.varint(ReleaseChannelField, releaseChannel.toLong())
        writer.string(LocaleLanguageField, localeLanguage)
        writer.string(LocaleCountryField, localeCountry)
        if (deviceBoard.isNotEmpty()) writer.string(DeviceBoardField, deviceBoard)
        deviceType?.let { writer.varint(DeviceTypeField, it.toLong()) }
        return writer.toByteArray()
    }

    companion object {
        private const val PlatformField = 1
        private const val AppVersionField = 2
        private const val MccField = 3
        private const val MncField = 4
        private const val OsVersionField = 5
        private const val ManufacturerField = 6
        private const val DeviceField = 7
        private const val OsBuildField = 8
        private const val PhoneIdField = 9
        private const val ReleaseChannelField = 10
        private const val LocaleLanguageField = 11
        private const val LocaleCountryField = 12
        private const val DeviceBoardField = 13
        private const val DeviceTypeField = 15
    }
}

/** `AppVersion` (`X.C1kZ`). */
internal data class WaAppVersion(
    val primary: Int,
    val secondary: Int,
    val tertiary: Int,
    val quaternary: Int = 0,
    val quinary: Int = 0
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter(24)
        writer.varint(1, primary.toLong())
        writer.varint(2, secondary.toLong())
        writer.varint(3, tertiary.toLong())
        if (quaternary != 0) writer.varint(4, quaternary.toLong())
        if (quinary != 0) writer.varint(5, quinary.toLong())
        return writer.toByteArray()
    }
}

/** `WebInfo` (`X.C1mA`), sent by the web/companion clients. */
internal data class WaWebInfo(
    val browser: String,
    val browserVersion: String,
    val webSubPlatform: Int = 0
) {
    fun encode(): ByteArray {
        val writer = WaProtoWriter(64)
        writer.varint(WebSubPlatformField, webSubPlatform.toLong())
        writer.string(BrowserField, browser)
        writer.string(BrowserVersionField, browserVersion)
        return writer.toByteArray()
    }

    companion object {
        private const val WebSubPlatformField = 4
        private const val BrowserField = 5
        private const val BrowserVersionField = 6
    }
}

/** Client platform values of `UserAgent.platform` (`X.C1kX`). */
internal enum class WaPlatform(val code: Int) {
    ANDROID(0),
    IOS(1),
    WEB(14)
}
