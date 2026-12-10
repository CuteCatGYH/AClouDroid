package app.acloudroid.qwq.ui.auth

import org.json.JSONObject

enum class AuthLoginMode {
    INPUT,
    WEB
}

data class TrustedPhoneOption(
    val id: Int,
    val displayNumber: String,
    val pushMode: String = ""
)

sealed interface DirectAuthPhase {
    data object Credentials : DirectAuthPhase
    data class TwoFactor(
        val appleId: String,
        val phones: List<TrustedPhoneOption>,
        val useSms: Boolean,
        val selectedPhoneId: Int,
        val smsOnly: Boolean,
        val sentSmsPhoneId: Int? = null
    ) : DirectAuthPhase
}

data class DirectAuthUiState(
    val phase: DirectAuthPhase = DirectAuthPhase.Credentials,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val errorCode: String? = null,
    val suggestWebFallback: Boolean = false,
    val resendCooldownSec: Int = 0,
    val statusNotice: String? = null
)

sealed interface DirectAuthOutcome {
    data class Done(
        val cookieString: String,
        val dsid: String,
        val ckDatabaseUrl: String,
        val isChinaMainland: Boolean,
        val hasHsaTrust: Boolean
    ) : DirectAuthOutcome

    data class NeedCode(
        val smsOnly: Boolean,
        val phones: List<TrustedPhoneOption>
    ) : DirectAuthOutcome

    data class Failed(
        val errorCode: String,
        val httpStatus: Int,
        val errorMessage: String,
        val stillNeedsCode: Boolean,
        val smsOnly: Boolean,
        val phones: List<TrustedPhoneOption>
    ) : DirectAuthOutcome
}

object DirectAuthParser {

    const val ERR_INVALID_CREDENTIALS = "INVALID_CREDENTIALS"
    const val ERR_INVALID_CODE = "INVALID_CODE"
    const val ERR_WEB_AUTH_REQUIRED = "WEB_AUTH_REQUIRED"
    const val ERR_ACCOUNT_LOCKED = "ACCOUNT_LOCKED"
    const val ERR_RATE_LIMITED = "RATE_LIMITED"
    const val ERR_TIMEOUT = "TIMEOUT"
    const val ERR_NETWORK = "NETWORK"
    const val ERR_AUTH_EXPIRED = "AUTH_EXPIRED"

    fun parse(rawJson: String): DirectAuthOutcome {
        return try {
            val obj = JSONObject(rawJson)
            val success = obj.optBoolean("success", false)
            val state = obj.optString("state", "")
            val smsOnly = obj.optBoolean("smsOnly", false)
            val phones = parseTrustedPhones(obj)

            if (success) {
                when (state) {
                    "DONE" -> DirectAuthOutcome.Done(
                        cookieString = obj.optString("cookieString", ""),
                        dsid = obj.optString("dsid", ""),
                        ckDatabaseUrl = obj.optString("ckDatabaseUrl", ""),
                        isChinaMainland = obj.optBoolean("isChina", true),
                        hasHsaTrust = obj.optBoolean("hasHsaTrust", false)
                    )
                    "NEED_CODE" -> DirectAuthOutcome.NeedCode(
                        smsOnly = smsOnly,
                        phones = phones
                    )
                    else -> DirectAuthOutcome.Failed(
                        errorCode = "UNKNOWN",
                        httpStatus = obj.optInt("httpStatus", 0),
                        errorMessage = obj.optString("errorMessage", "Unexpected auth state: $state"),
                        stillNeedsCode = false,
                        smsOnly = smsOnly,
                        phones = phones
                    )
                }
            } else {
                DirectAuthOutcome.Failed(
                    errorCode = obj.optString("errorCode", "UNKNOWN"),
                    httpStatus = obj.optInt("httpStatus", 0),
                    errorMessage = obj.optString("errorMessage", ""),
                    stillNeedsCode = state == "NEED_CODE",
                    smsOnly = smsOnly,
                    phones = phones
                )
            }
        } catch (e: Exception) {
            DirectAuthOutcome.Failed(
                errorCode = "PARSE",
                httpStatus = 0,
                errorMessage = e.message ?: "Malformed response",
                stillNeedsCode = false,
                smsOnly = false,
                phones = emptyList()
            )
        }
    }

    private fun parseTrustedPhones(obj: JSONObject): List<TrustedPhoneOption> {
        val arr = obj.optJSONArray("trustedPhones") ?: return emptyList()
        val list = ArrayList<TrustedPhoneOption>(arr.length())
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optInt("id", 0)
            if (id <= 0) continue
            val number = item.optString("numberWithDialCode", "")
                .ifBlank { item.optString("obfuscatedNumber", "") }
                .ifBlank { "#$id" }
            list.add(
                TrustedPhoneOption(
                    id = id,
                    displayNumber = number,
                    pushMode = item.optString("pushMode", "")
                )
            )
        }
        return list
    }
}
