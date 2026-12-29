package app.acloudroid.qwq.feature.storage.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageModelsTest {

    @Test
    fun `formatAppleStorageSize uses binary 1024 units matching iCloud web storage display`() {
        val mb = 1_048_576L
        val gb = 1_073_741_824L
        assertEquals("0 B", StorageApiFormatters.formatAppleStorageSize(0L))
        assertEquals("512 B", StorageApiFormatters.formatAppleStorageSize(512L))
        assertEquals("404.1 MB", StorageApiFormatters.formatAppleStorageSize((404.1 * mb).toLong()))
        assertEquals("289.9 MB", StorageApiFormatters.formatAppleStorageSize((289.9 * mb).toLong()))
        assertEquals("281 GB", StorageApiFormatters.formatAppleStorageSize(281L * gb))
        assertEquals("801.3 GB", StorageApiFormatters.formatAppleStorageSize((801.3 * gb).toLong()))
        assertEquals("1.2 TB", StorageApiFormatters.formatAppleStorageSize((1246.7 * gb).toLong()))
        assertEquals("801.3" to "GB", StorageApiFormatters.splitAppleStorageSize((801.3 * gb).toLong()))
        assertEquals("1.2" to "TB", StorageApiFormatters.splitAppleStorageSize((1246.7 * gb).toLong()))
    }

    @Test
    fun `formatStorageTierBadge recognizes standard iCloud binary and decimal tiers`() {
        assertEquals("5 GB", StorageApiFormatters.formatStorageTierBadge(5L * 1073741824L))
        assertEquals("50 GB", StorageApiFormatters.formatStorageTierBadge(50L * 1073741824L))
        assertEquals("200 GB", StorageApiFormatters.formatStorageTierBadge(200L * 1073741824L))
        assertEquals("2 TB", StorageApiFormatters.formatStorageTierBadge(2L * 1099511627776L))
        assertEquals("6 TB", StorageApiFormatters.formatStorageTierBadge(6L * 1_000_000_000_000L))
        assertEquals("12 TB", StorageApiFormatters.formatStorageTierBadge(12L * 1099511627776L))
    }

    @Test
    fun `parseStorageUsageSnapshot parses media categories sorted descending and family members`() {
        val raw = """
            {
              "storageUsageInfo": {
                "compStorageInBytes": 0,
                "usedStorageInBytes": 1246700000000,
                "totalStorageInBytes": 2048000000000,
                "commerceStorageInBytes": 2048000000000
              },
              "storageUsageByMedia": [
                {"mediaKey": "mail", "displayLabel": "Mail", "displayColor": "0a84ff", "usageInBytes": 289900000},
                {"mediaKey": "photos", "displayLabel": "Photos", "displayColor": "ffcc00", "usageInBytes": 395300000000},
                {"mediaKey": "backup", "displayLabel": "Backup", "displayColor": "5856d6", "usageInBytes": 462900000000},
                {"mediaKey": "docs", "displayLabel": "Documents", "displayColor": "ff9500", "usageInBytes": 86800000000}
              ],
              "quotaStatus": {
                "overQuota": false,
                "haveMaxQuotaTier": false,
                "almost-full": false,
                "paidQuota": true
              },
              "familyStorageUsageInfo": {
                "mediaKey": "family",
                "displayLabel": "Family",
                "displayColor": "2ac7b8",
                "usageInBytes": 303400000000,
                "familyMembers": [
                  {"appleId": "b@icloud.com", "dsid": 222, "id": "m2", "firstName": "喵", "lastName": "浣", "fullName": "喵浣", "usageInBytes": 14700000000},
                  {"appleId": "a@icloud.com", "dsid": 111, "id": "m1", "firstName": "俊环", "lastName": "王", "fullName": "王俊环", "usageInBytes": 281000000000}
                ]
              }
            }
        """.trimIndent()

        val snap = StorageApiFormatters.parseStorageUsageSnapshot(raw)
        assertNotNull(snap)
        snap!!
        assertEquals(2048000000000L, snap.totalBytes)
        assertEquals(801300000000L, snap.availableBytes)
        assertEquals(listOf("backup", "photos", "docs", "mail"), snap.mediaCategories.map { it.mediaKey })
        assertTrue(snap.quotaStatus.paidQuota)
        assertFalse(snap.quotaStatus.haveMaxQuotaTier)

        val family = snap.familyStorage
        assertNotNull(family)
        assertEquals(303400000000L, family!!.usageInBytes)
        assertEquals(listOf("111", "222"), family.members.map { it.dsid })
        assertEquals("王", family.members[0].initials())
    }

    @Test
    fun `parseStorageUsageSnapshot handles solo account without familyStorageUsageInfo`() {
        val raw = """
            {
              "storageUsageInfo": {
                "compStorageInBytes": 0,
                "usedStorageInBytes": 2500000000,
                "totalStorageInBytes": 5368709120,
                "commerceStorageInBytes": 0
              },
              "storageUsageByMedia": [
                {"mediaKey": "photos", "displayLabel": "Photos", "displayColor": "ffcc00", "usageInBytes": 2500000000}
              ],
              "quotaStatus": {"overQuota": false, "haveMaxQuotaTier": false, "almost-full": false, "paidQuota": false}
            }
        """.trimIndent()

        val snap = StorageApiFormatters.parseStorageUsageSnapshot(raw)
        assertNotNull(snap)
        assertNull(snap!!.familyStorage)
        assertEquals("5 GB", StorageApiFormatters.formatStorageTierBadge(snap.totalBytes))
    }

    @Test
    fun `parseUpgradeScreen extracts selectable plans, footer, and primary action`() {
        val raw = """
            {
              "content": {
                "header": {
                  "imageURL": "https://example.com/icon.png",
                  "title": "更多储存空间和强大功能",
                  "message": "所有 iCloud+ 方案都包含专用代理。"
                },
                "purchaseOptions": [
                  {
                    "planName": "6 TB",
                    "title": "6 TB",
                    "subtitle": "每月只需 ¥198.00",
                    "details": "摄影师和内容创作者的理想方案。",
                    "footer": "方案将以 ¥198.00/月的价格自动续期。",
                    "buyParams": "productType=A&salableAdamId=6000",
                    "selected": true
                  },
                  {
                    "planName": "12 TB",
                    "title": "12 TB",
                    "subtitle": "每月只需 ¥398.00",
                    "details": "为高级用户准备的最大容量方案。",
                    "footer": "方案将以 ¥398.00/月的价格自动续期。",
                    "buyParams": "productType=A&salableAdamId=12000",
                    "selected": false
                  }
                ],
                "actions": [
                  {"title": "取消", "action": "dismiss", "isDefault": false, "id": "cancel", "url": "", "urlOnActionComplete": ""},
                  {"title": "升级方案", "action": "buy", "isDefault": true, "id": "buy", "url": "", "urlOnActionComplete": ""}
                ]
              }
            }
        """.trimIndent()

        val screen = StorageApiFormatters.parseUpgradeScreen(raw)
        assertNotNull(screen)
        assertEquals("更多储存空间和强大功能", screen!!.title)
        assertEquals("升级方案", screen.primaryActionTitle)
        assertEquals(2, screen.options.size)
        assertTrue(screen.options[0].selected)
        assertEquals("每月只需 ¥198.00", screen.options[0].subtitle)
    }

    @Test
    fun `isAllowedICloudHost strictly validates Apple HTTPS hosts`() {
        assertTrue(StorageApiFormatters.isAllowedICloudHost("https://setup.icloud.com.cn"))
        assertTrue(StorageApiFormatters.isAllowedICloudHost("https://p203-setup.icloud.com.cn"))
        assertTrue(StorageApiFormatters.isAllowedICloudHost("https://gatewayws.icloud.com/acsegateway"))
        assertFalse(StorageApiFormatters.isAllowedICloudHost("http://setup.icloud.com.cn"))
        assertFalse(StorageApiFormatters.isAllowedICloudHost("https://evil-icloud.com"))
        assertFalse(StorageApiFormatters.isAllowedICloudHost("https://icloud.com.evil.org"))
    }

    @Test
    fun `continue on device payloads encode feature, context, and buyParams properly`() {
        val manageObj = JSONObject(StorageApiFormatters.buildContinueOnDeviceManagePayload())
        assertEquals("iCloudStorageManage", manageObj.getString("feature"))

        val upgradeObj = JSONObject(StorageApiFormatters.buildContinueOnDeviceUpgradePayload("a=1 & b=2"))
        assertEquals("iCloudPlanUpgradePayOnDevice", upgradeObj.getString("feature"))
        assertEquals(
            StorageApiFormatters.encodeBase64("externalApp_com.apple.icloud_yourStoragePage"),
            upgradeObj.getString("context")
        )
        assertEquals("a%3D1%26b%3D2", upgradeObj.getString("action"))
    }

    @Test
    fun `parseEligibleDevices and parseBackupDeviceCount handle standard payloads`() {
        val cod = """{"ContinueOnDeviceEligibleDeviceInfo":["雨的Apple Watch 11","iPhone","MacBook"]}"""
        assertEquals(listOf("雨的Apple Watch 11", "iPhone", "MacBook"), StorageApiFormatters.parseEligibleDevices(cod))

        // Only devices with non-empty latestBackup count as iCloud Backup devices (matches RootComponentRoute.js)
        val appleDevices = """
            {"devices":[
                {"name":"iPhone 16 Pro","latestBackup":"2026-12-28T10:00:00Z"},
                {"name":"iPad Pro","latestBackup":"2026-12-27T12:00:00Z"},
                {"name":"iPhone Backup","latestBackup":"2026-12-20T08:00:00Z"},
                {"name":"MacBook Pro"},
                {"name":"Apple Watch 11","latestBackup":""}
            ]}
        """.trimIndent()
        assertEquals(3, StorageApiFormatters.parseBackupDeviceCount(appleDevices))

        val altFlagDevices = """{"devices":[{"name":"iPhone","hasBackup":true},{"name":"iPad","hasBackup":true},{"name":"Mac","hasBackup":false}]}"""
        assertEquals(2, StorageApiFormatters.parseBackupDeviceCount(altFlagDevices))
    }

    @Test
    fun `parseCloudLibraryPhotoVideoCounts parses PrimarySync-0000-LI lookup payload`() {
        val raw = """
            {
              "records": [
                {
                  "recordName": "PrimarySync-0000-LI",
                  "fields": {
                    "photosCount": {"value": 14562, "type": "INT64"},
                    "videosCount": {"value": 2293, "type": "INT64"}
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(14562 to 2293, StorageApiFormatters.parseCloudLibraryPhotoVideoCounts(raw))
    }

    @Test
    fun `extractContactPhotoMap maps family member email and name to photo url`() {
        val raw = """
            {
              "success": true,
              "contacts": [
                {
                  "firstName": "俊环",
                  "lastName": "王",
                  "emailAddresses": [{"label": "HOME", "field": "Wang@iCloud.com"}],
                  "photo": {"url": "https://p203-contacts.icloud.com.cn/photo/abc"}
                },
                {
                  "firstName": "浣",
                  "lastName": "喵",
                  "photo": {"url": "https://p203-contacts.icloud.com.cn/photo/xyz"}
                }
              ]
            }
        """.trimIndent()
        val (byEmail, byName) = StorageApiFormatters.extractContactPhotoMap(raw)
        assertEquals("https://p203-contacts.icloud.com.cn/photo/abc", byEmail["wang@icloud.com"])
        assertEquals("https://p203-contacts.icloud.com.cn/photo/xyz", byName["喵浣"])
    }

    @Test
    fun `sanitizeCookieHeader drops cleared empty cookie entries`() {
        val raw = "X-APPLE-WEBAUTH-TOKEN=abc; X-APPLE-WEBAUTH-HSA-LOGIN=; X-APPLE-WEBAUTH-HSA-TRUST=xyz; EMPTY=   ; NO_EQ"
        assertEquals(
            "X-APPLE-WEBAUTH-TOKEN=abc; X-APPLE-WEBAUTH-HSA-TRUST=xyz",
            StorageApiFormatters.sanitizeCookieHeader(raw)
        )
    }
}
