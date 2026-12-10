package app.acloudroid.qwq.ui.auth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectAuthParserTest {

    @Test
    fun `parse DONE response extracts cookies and routing fields`() {
        val json = """
            {
              "success": true,
              "state": "DONE",
              "cookieString": "X-APPLE-WEBAUTH-TOKEN=tok; X-APPLE-WEBAUTH-HSA-TRUST=hsa",
              "dsid": "123456789",
              "ckDatabaseUrl": "https://p12-ckdatabasews.icloud.com.cn",
              "isChina": true,
              "hasHsaTrust": true
            }
        """.trimIndent()

        val outcome = DirectAuthParser.parse(json)
        assertTrue(outcome is DirectAuthOutcome.Done)
        val done = outcome as DirectAuthOutcome.Done
        assertEquals("123456789", done.dsid)
        assertEquals("https://p12-ckdatabasews.icloud.com.cn", done.ckDatabaseUrl)
        assertTrue(done.isChinaMainland)
        assertTrue(done.hasHsaTrust)
        assertTrue(done.cookieString.contains("X-APPLE-WEBAUTH-TOKEN=tok"))
    }

    @Test
    fun `parse NEED_CODE response extracts trusted phones and smsOnly flag`() {
        val json = """
            {
              "success": true,
              "state": "NEED_CODE",
              "smsOnly": false,
              "trustedPhones": [
                {"id": 1, "numberWithDialCode": "+86 ••• •••• 1234", "pushMode": "sms"},
                {"id": 2, "obfuscatedNumber": "•••• 5678"}
              ]
            }
        """.trimIndent()

        val outcome = DirectAuthParser.parse(json)
        assertTrue(outcome is DirectAuthOutcome.NeedCode)
        val need = outcome as DirectAuthOutcome.NeedCode
        assertFalse(need.smsOnly)
        assertEquals(2, need.phones.size)
        assertEquals("+86 ••• •••• 1234", need.phones[0].displayNumber)
        assertEquals("•••• 5678", need.phones[1].displayNumber)
    }

    @Test
    fun `parse WEB_AUTH_REQUIRED failure preserves error code and state`() {
        val json = """
            {
              "success": false,
              "errorCode": "WEB_AUTH_REQUIRED",
              "httpStatus": 403,
              "errorMessage": "Apple requires interactive web verification."
            }
        """.trimIndent()

        val outcome = DirectAuthParser.parse(json)
        assertTrue(outcome is DirectAuthOutcome.Failed)
        val failed = outcome as DirectAuthOutcome.Failed
        assertEquals(DirectAuthParser.ERR_WEB_AUTH_REQUIRED, failed.errorCode)
        assertEquals(403, failed.httpStatus)
        assertFalse(failed.stillNeedsCode)
    }

    @Test
    fun `parse INVALID_CODE during 2FA keeps stillNeedsCode true`() {
        val json = """
            {
              "success": false,
              "errorCode": "INVALID_CODE",
              "httpStatus": 400,
              "state": "NEED_CODE",
              "errorMessage": "Incorrect verification code."
            }
        """.trimIndent()

        val outcome = DirectAuthParser.parse(json)
        assertTrue(outcome is DirectAuthOutcome.Failed)
        val failed = outcome as DirectAuthOutcome.Failed
        assertEquals(DirectAuthParser.ERR_INVALID_CODE, failed.errorCode)
        assertTrue(failed.stillNeedsCode)
    }
}
