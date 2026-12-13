package app.acloudroid.qwq.feature.photos.data

import app.acloudroid.qwq.data.session.SessionManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ICloudLibraryMetaFetcherTest {

    @Test
    fun `parses CloudKit HyperionIndexCountLookup batch response`() {
        val json = """
            {
              "batch": [
                {
                  "records": [
                    {
                      "recordName": "CPLAssetByAssetDateWithoutHiddenOrDeleted",
                      "fields": {
                        "itemCount": {
                          "value": 16557,
                          "type": "INT64"
                        }
                      }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        assertEquals(16557, ICloudLibraryMetaFetcher.parseHyperionCountResponse(json))
    }

    @Test
    fun `parses direct records query response`() {
        val json = """
            {
              "records": [
                {
                  "fields": {
                    "itemCount": { "value": 4210 }
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(4210, ICloudLibraryMetaFetcher.parseHyperionCountResponse(json))
    }

    @Test
    fun `returns null for empty or zero responses`() {
        assertNull(ICloudLibraryMetaFetcher.parseHyperionCountResponse(null))
        assertNull(ICloudLibraryMetaFetcher.parseHyperionCountResponse(""))
        assertNull(ICloudLibraryMetaFetcher.parseHyperionCountResponse("{}"))
        assertNull(ICloudLibraryMetaFetcher.parseHyperionCountResponse("""{"batch":[{"records":[{"fields":{"itemCount":{"value":0}}}]}]}"""))
    }

    @Test
    fun `validates image magic bytes for cached avatars`() {
        val jpeg = ByteArray(300).apply {
            this[0] = 0xFF.toByte()
            this[1] = 0xD8.toByte()
        }
        val png = ByteArray(300).apply {
            this[0] = 0x89.toByte()
            this[1] = 'P'.code.toByte()
        }
        val html = "<html>401 Unauthorized</html>".repeat(15).toByteArray()
        assertTrue(SessionManager.isValidImageBytes(jpeg))
        assertTrue(SessionManager.isValidImageBytes(png))
        assertFalse(SessionManager.isValidImageBytes(html))
        assertFalse(SessionManager.isValidImageBytes(ByteArray(100)))
    }

    @Test
    fun `parses and maps multi-smart-album HyperionIndexCountLookup batch response`() {
        val json = """
            {
              "batch": [
                {
                  "records": [
                    {
                      "recordName": "CPLAssetInSmartAlbumByAssetDate:Screenshot",
                      "fields": { "itemCount": { "value": 4460 } }
                    },
                    {
                      "recordName": "CPLAssetInSmartAlbumByAssetDate:Panorama",
                      "fields": { "itemCount": { "value": 33 } }
                    },
                    {
                      "recordName": "CPLAssetInSmartAlbumByAssetDate:Depth",
                      "fields": { "itemCount": { "value": 11 } }
                    },
                    {
                      "recordName": "CPLAssetInSmartAlbumByAssetDate:Selfie",
                      "fields": { "itemCount": { "value": 0 } }
                    },
                    {
                      "recordName": "CPLAssetHiddenByAssetDate",
                      "fields": { "itemCount": { "value": 0 } }
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val rawMap = ICloudLibraryMetaFetcher.parseHyperionCountMapResponse(json)
        val mapped = ICloudLibraryMetaFetcher.mapHyperionCountsToSmartKeys(rawMap)
        assertEquals(4460, mapped["SCREENSHOT"])
        assertEquals(33, mapped["PANORAMA"])
        assertEquals(11, mapped["DEPTH"])
        assertEquals(0, mapped["SELFIE"])
        assertEquals(0, mapped["HIDDEN"])
    }
}
