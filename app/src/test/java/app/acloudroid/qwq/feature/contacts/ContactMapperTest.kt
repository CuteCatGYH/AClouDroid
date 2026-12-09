package app.acloudroid.qwq.feature.contacts

import android.provider.ContactsContract.CommonDataKinds
import app.acloudroid.qwq.feature.contacts.data.ContactImHandle
import app.acloudroid.qwq.feature.contacts.data.ContactLabeledValue
import app.acloudroid.qwq.feature.contacts.data.ContactMapper
import app.acloudroid.qwq.feature.contacts.data.ContactPostalAddress
import app.acloudroid.qwq.feature.contacts.data.ICloudContact
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactMapperTest {

    @Test
    fun customPhoneAndEmailLabelsRoundTripLosslessly() {
        val customPhoneLabels = listOf("中国移动", "香港", "🇵🇭", "IPHONE")
        for (lbl in customPhoneLabels) {
            val (type, androidLabel) = ContactMapper.iCloudPhoneLabelToAndroid(lbl)
            assertEquals(CommonDataKinds.Phone.TYPE_CUSTOM, type)
            assertEquals(lbl, androidLabel)
            assertEquals(lbl, ContactMapper.androidPhoneTypeToICloud(type, androidLabel))
        }

        val (mobType, mobLabel) = ContactMapper.iCloudPhoneLabelToAndroid("MOBILE")
        assertEquals(CommonDataKinds.Phone.TYPE_MOBILE, mobType)
        assertNull(mobLabel)
        assertEquals("MOBILE", ContactMapper.androidPhoneTypeToICloud(mobType, mobLabel))

        val customEmailLabels = listOf("Gmail", "iCloud", "QQ", "私人")
        for (lbl in customEmailLabels) {
            val (type, androidLabel) = ContactMapper.iCloudEmailLabelToAndroid(lbl)
            assertEquals(CommonDataKinds.Email.TYPE_CUSTOM, type)
            assertEquals(lbl, androidLabel)
            assertEquals(lbl, ContactMapper.androidEmailTypeToICloud(type, androidLabel))
        }
    }

    @Test
    fun birthdayHandlesStandardAndYearlessFormats() {
        assertEquals("1999-05-20", ContactMapper.iCloudBirthdayToAndroid("1999-05-20", false))
        assertEquals("--05-20", ContactMapper.iCloudBirthdayToAndroid("1604-05-20", false))
        assertEquals("--05-20", ContactMapper.iCloudBirthdayToAndroid("2000-05-20", true))

        val (b1, y1) = ContactMapper.androidBirthdayToICloud("1999-05-20")
        assertEquals("1999-05-20", b1)
        assertFalse(y1)

        val (b2, y2) = ContactMapper.androidBirthdayToICloud("--05-20")
        assertEquals("1604-05-20", b2)
        assertTrue(y2)
    }

    @Test
    fun displayNameRespectsCjkAndWesternAndCompanyCards() {
        val cjk = ICloudContact(contactId = "1", firstName = "三", lastName = "张")
        assertEquals("张三", ContactMapper.buildDisplayName(cjk))

        val western = ICloudContact(contactId = "2", firstName = "John", lastName = "Appleseed")
        assertEquals("John Appleseed", ContactMapper.buildDisplayName(western))

        val company = ICloudContact(contactId = "3", companyName = "AClouDroid Labs", isCompany = true)
        assertEquals("AClouDroid Labs", ContactMapper.buildDisplayName(company))
    }

    @Test
    fun relationAndImMappingsRoundTrip() {
        val (relType, relLbl) = ContactMapper.iCloudRelationLabelToAndroid("YoungerBrother")
        assertEquals(CommonDataKinds.Relation.TYPE_CUSTOM, relType)
        assertEquals("YoungerBrother", relLbl)
        assertEquals("YoungerBrother", ContactMapper.androidRelationTypeToICloud(relType, relLbl))

        val (fatherType, fatherLbl) = ContactMapper.iCloudRelationLabelToAndroid("FATHER")
        assertEquals(CommonDataKinds.Relation.TYPE_FATHER, fatherType)
        assertNull(fatherLbl)
        assertEquals("FATHER", ContactMapper.androidRelationTypeToICloud(fatherType, fatherLbl))

        val (wxProto, wxCustom) = ContactMapper.iCloudImServiceToAndroid("WeChat", "WeChat")
        assertEquals(CommonDataKinds.Im.PROTOCOL_CUSTOM, wxProto)
        assertEquals("WeChat", wxCustom)
        assertEquals("WeChat", ContactMapper.androidImProtocolToICloud(wxProto, wxCustom))

        val (qqProto, qqCustom) = ContactMapper.iCloudImServiceToAndroid("QQ", "QQ")
        assertEquals(CommonDataKinds.Im.PROTOCOL_QQ, qqProto)
        assertNull(qqCustom)
        assertEquals("QQ", ContactMapper.androidImProtocolToICloud(qqProto, qqCustom))
    }

    @Test
    fun startupJsonAndToGoContactJsonPreserveStructuredFields() {
        val contact = ICloudContact(
            contactId = "CID-1",
            etag = "E1",
            firstName = "三",
            lastName = "张",
            phoneticFirstName = "san",
            phoneticLastName = "zhang",
            companyName = "AClouDroid",
            jobTitle = "Engineer",
            birthday = "1995-08-18",
            notes = "测试备注",
            phones = listOf(ContactLabeledValue("中国移动", "+8613800138000")),
            emailAddresses = listOf(ContactLabeledValue("iCloud", "demo@icloud.com")),
            streetAddresses = listOf(
                ContactPostalAddress(
                    label = "HOME",
                    street = "山东路 1 号",
                    subLocality = "市北区",
                    city = "青岛市",
                    state = "山东省",
                    postalCode = "266000",
                    country = "中国",
                    countryCode = "cn",
                )
            ),
            urls = listOf(ContactLabeledValue("HOMEPAGE", "https://example.com")),
            relatedNames = listOf(ContactLabeledValue("FATHER", "张大")),
            ims = listOf(ContactImHandle("WeChat", "WeChat", "wx_123")),
        )
        val json = ContactMapper.toGoContactJson(contact)
        val parsed = ContactMapper.parseStartupPayload("""{"syncToken":"S1","prefToken":"P1","contacts":[$json],"groups":[{"groupId":"G1","name":"家人","etag":"GE1","contactIds":["CID-1"]}]}""")
        assertEquals("S1", parsed.syncToken)
        assertEquals(1, parsed.contacts.size)
        assertEquals(1, parsed.groups.size)
        val p = parsed.contacts[0]
        assertEquals("CID-1", p.contactId)
        assertEquals("中国移动", p.phones[0].label)
        assertEquals("市北区", p.streetAddresses[0].subLocality)
        assertEquals("wx_123", p.ims[0].userName)
        assertEquals("家人", parsed.groups[0].name)
        assertEquals(listOf("CID-1"), parsed.groups[0].contactIds)
    }

    @Test
    fun socialProfilesFilterAppleInternalAndRoundTripViaIm() {
        val rawPayload = """
            {
              "syncToken":"S2",
              "prefToken":"P2",
              "contacts":[
                {
                  "contactId":"C-TW",
                  "etag":"E1",
                  "firstName":"华泽",
                  "lastName":"莫",
                  "profiles":[
                    {"field":"x-apple:RYQ59","user":"RYQ59"},
                    {"field":"http://twitter.com/meow_huan","label":"TWITTER"},
                    {"field":"http://twitter.com/XUEQIUxka","label":"TWITTER","user":"XUEQIUxka"}
                  ]
                }
              ],
              "groups":[]
            }
        """.trimIndent()
        val parsed = ContactMapper.parseStartupPayload(rawPayload)
        val c = parsed.contacts.single()
        assertEquals(2, c.profiles.size)

        val (proto1, handle1) = ContactMapper.iCloudProfileToAndroidIm(c.profiles[0])
        assertEquals("Twitter", proto1)
        assertEquals("@meow_huan", handle1)

        val (proto2, handle2) = ContactMapper.iCloudProfileToAndroidIm(c.profiles[1])
        assertEquals("Twitter", proto2)
        assertEquals("@XUEQIUxka", handle2)

        // Untouched round-trip preserves original URL verbatim
        val untouched = ContactMapper.androidImToICloudProfile(
            customProtocol = proto1,
            handle = handle1,
            originalLabel = c.profiles[0].label,
            originalUrl = c.profiles[0].url,
        )
        assertEquals("TWITTER", untouched.label)
        assertEquals("http://twitter.com/meow_huan", untouched.url)

        // Edited handle updates URL cleanly
        val edited = ContactMapper.androidImToICloudProfile(
            customProtocol = "Twitter",
            handle = "@new_handle",
            originalLabel = "TWITTER",
            originalUrl = "http://twitter.com/meow_huan",
        )
        assertEquals("TWITTER", edited.label)
        assertEquals("https://twitter.com/new_handle", edited.url)
        assertEquals("new_handle", edited.user)
    }
}
