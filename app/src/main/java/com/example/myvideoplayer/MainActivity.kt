private fun verifyPinOrBiometric(onSuccess: () -> Unit) {
    val strictAppPinOnly = extrasPrefs.getBoolean("strict_app_pin_only", true)
    val savedPin = extrasPrefs.getString("app_lock_pin", "") ?: ""

    if (strictAppPinOnly) {
        if (savedPin.isNotEmpty()) {
            showPinUnlockDialog(onSuccess)
        } else {
            onSuccess()
        }
        return
    }

    val canBio = runCatching {
        BiometricManager.from(this).canAuthenticate(
            BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
        ) == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    if (!canBio) {
        showPinUnlockDialog(onSuccess)
        return
    }

    isPromptShowing = true
    runCatching {
        BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(r: BiometricPrompt.AuthenticationResult) {
                    isPromptShowing = false
                    onSuccess()
                }
                override fun onAuthenticationError(c: Int, s: CharSequence) {
                    isPromptShowing = false
                    showPinUnlockDialog(onSuccess)
                }
            }
        ).authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Zeno Player Locked")
                .setSubtitle("Fingerprint / Face or App PIN")
                .setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
                )
                .build()
        )
    }.onFailure {
        isPromptShowing = false
        showPinUnlockDialog(onSuccess)
    }
}
