package com.terminal.plugin.engine

/** What Android's install failure codes mean, and what can be done about them. */
object InstallErrors {
    fun explain(answer: String, packageName: String): String = when {
        "INSTALL_FAILED_INSUFFICIENT_STORAGE" in answer ->
            "The phone doesn't have enough free storage. Free some space and try again."
        "INSTALL_FAILED_UPDATE_INCOMPATIBLE" in answer ->
            "The installed app was signed with a different key. Use the same signing key, or uninstall the " +
                "old app yourself. Uninstalling deletes its data: adb uninstall $packageName"
        "INSTALL_FAILED_VERSION_DOWNGRADE" in answer ->
            "A newer version is installed. Raise versionCode, or uninstall it yourself (its data is deleted)."
        "INSTALL_FAILED_OLDER_SDK" in answer ->
            "The app's minSdk is higher than this phone's Android version."
        "INSTALL_FAILED_NO_MATCHING_ABIS" in answer ->
            "The APK's native libraries don't include one for this phone's processor."
        "INSTALL_PARSE_FAILED_NO_CERTIFICATES" in answer ->
            "The APK isn't signed correctly. Build a signed APK."
        "INSTALL_FAILED_TEST_ONLY" in answer ->
            "The APK is marked test-only. Build it without that mark."
        "INSTALL_FAILED_DUPLICATE_PERMISSION" in answer ->
            "Another installed app already defines one of this app's custom permissions."
        "INSTALL_FAILED_CONFLICTING_PROVIDER" in answer ->
            "Another installed app already uses one of this app's content provider authorities."
        "INSTALL_FAILED_VERIFICATION_FAILURE" in answer ->
            "Android's app verification blocked the install. Check what the phone's screen says."
        "INSTALL_FAILED_USER_RESTRICTED" in answer || "INSTALL_FAILED_ABORTED" in answer ->
            "The install was declined or isn't allowed for this user. Check any prompt on the phone's screen."
        "did not answer in time" in answer ->
            "The install is still waiting. Check the phone's screen for a Play Protect or install prompt."
        else -> "See the message above; searching for its INSTALL_… code usually explains it."
    }
}
