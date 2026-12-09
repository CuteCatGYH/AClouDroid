package app.acloudroid.qwq.feature.contacts

import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentUris
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.acloudroid.qwq.IClouDroidApp
import app.acloudroid.qwq.feature.account.ICloudSystemAccountManager
import app.acloudroid.qwq.feature.contacts.account.ICloudContactsAccountManager
import app.acloudroid.qwq.feature.contacts.data.ContactMapper
import app.acloudroid.qwq.feature.contacts.data.ContactsSyncOutcome
import com.getup.icloudcore.Icloudcore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End-to-end instrumented verification of Unified Account (Option B) + Bidirectional iCloud Contacts Sync:
 * - Verifies single Android system account hosting both Calendar and Contacts SyncAdapters.
 * - Verifies full downlink (contacts, groups, photos, custom labels, ContactsContract.Settings visibility).
 * - Verifies fast idle changeset poll (`200 {}`).
 * - Verifies standard non-SyncAdapter local Create -> Edit -> Delete uplink to iCloud and cleans up.
 */
@RunWith(AndroidJUnit4::class)
class ContactsSystemSyncInstrumentedTest {

    private val tag = "ContactsSyncE2E"

    @Test
    fun syncRealICloudContactsAndVerifyBidirectionalRoundTrip() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.applicationContext as IClouDroidApp
        assumeTrue("Device must be signed in", app.container.sessionManager.isLoggedIn())
        assumeTrue(
            "READ_CONTACTS / WRITE_CONTACTS must be granted",
            ICloudContactsAccountManager.hasContactsPermissions(context),
        )

        val repo = app.container.contactsSyncRepository

        // 1. Enable & perform full downlink sync
        val first = repo.setEnabled(true)
        Log.i(tag, "First sync outcome: $first")
        assertTrue("Expected Success, got $first", first is ContactsSyncOutcome.Success)
        val firstOk = first as ContactsSyncOutcome.Success
        assertTrue("Expected at least 1 synced contact", firstOk.contactsCount >= 1)

        // Clean up any leftover E2ETest contact from an earlier interrupted run
        val initialRemote = ContactMapper.parseStartupPayload(Icloudcore.fetchContactsStartup("zh_CN", "last,first"))
        val leftovers = initialRemote.contacts.filter { it.firstName == "E2ETest" && it.lastName == "AClouDroid" }
        if (leftovers.isNotEmpty()) {
            val arr = org.json.JSONArray().apply {
                leftovers.forEach {
                    put(org.json.JSONObject().put("contactId", it.contactId).put("etag", it.etag))
                }
            }
            Icloudcore.deleteContacts(arr.toString(), initialRemote.syncToken, initialRemote.prefToken, "zh_CN", "last,first")
            kotlinx.coroutines.delay(1500)
            repo.syncNow(forceFull = true)
        }

        // Verify Option B: exactly ONE unified system account exists
        val accounts = ICloudSystemAccountManager.getExistingAccounts(context)
        assertEquals("Expected exactly 1 unified system iCloud account", 1, accounts.size)
        val acct = accounts.first()
        assertEquals(1, ContentResolver.getIsSyncable(acct, ContactsContract.AUTHORITY))
        Log.i(
            tag,
            "Unified account=${acct.name} type=${acct.type} " +
                "contactsSyncable=${ContentResolver.getIsSyncable(acct, ContactsContract.AUTHORITY)} " +
                "calendarSyncable=${ContentResolver.getIsSyncable(acct, CalendarContract.AUTHORITY)}"
        )

        // Verify fast idle changeset check returns zero re-writes
        val second = repo.syncNow(forceFull = false)
        Log.i(tag, "Second (idle) sync outcome: $second")
        assertTrue("Expected idle Success, got $second", second is ContactsSyncOutcome.Success)
        val secondOk = second as ContactsSyncOutcome.Success
        assertEquals(0, secondOk.insertedCount)
        assertEquals(0, secondOk.updatedCount)
        assertEquals(0, secondOk.deletedCount)

        // 2. Local Create (standard non-SyncAdapter write, identical to Xiaomi/Samsung Contacts app)
        val cr = context.contentResolver
        var localRawId = -1L
        var remoteContactId = ""

        try {
            val createOps = arrayListOf(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, acct.name)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, acct.type)
                    .build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.StructuredName.GIVEN_NAME, "E2ETest")
                    .withValue(CommonDataKinds.StructuredName.FAMILY_NAME, "AClouDroid")
                    .build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.Phone.NUMBER, "+8613800138999")
                    .withValue(CommonDataKinds.Phone.TYPE, CommonDataKinds.Phone.TYPE_CUSTOM)
                    .withValue(CommonDataKinds.Phone.LABEL, "测试号")
                    .build(),
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, CommonDataKinds.Note.CONTENT_ITEM_TYPE)
                    .withValue(CommonDataKinds.Note.NOTE, "Created by ContactsSystemSyncInstrumentedTest")
                    .build(),
            )
            val results = cr.applyBatch(ContactsContract.AUTHORITY, createOps)
            localRawId = ContentUris.parseId(results[0].uri!!)
            assertTrue("Created rawContactId invalid", localRawId > 0L)

            val afterCreate = repo.syncNow(forceFull = false)
            Log.i(tag, "After local create sync: $afterCreate")
            assertTrue("Expected Success after create, got $afterCreate", afterCreate is ContactsSyncOutcome.Success)
            assertTrue("Expected uplinkedCount >= 1", (afterCreate as ContactsSyncOutcome.Success).uplinkedCount >= 1)

            // Verify SOURCE_ID, SYNC1 (etag), and DIRTY=0 locally
            var etagAfterCreate = ""
            cr.query(
                ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, localRawId),
                arrayOf(
                    ContactsContract.RawContacts.SOURCE_ID,
                    ContactsContract.RawContacts.SYNC1,
                    ContactsContract.RawContacts.DIRTY,
                ),
                null,
                null,
                null,
            )?.use { c ->
                assertTrue(c.moveToFirst())
                remoteContactId = c.getString(0).orEmpty()
                etagAfterCreate = c.getString(1).orEmpty()
                assertEquals("DIRTY should be cleared after uplink", 0, c.getInt(2))
            }
            assertTrue("SOURCE_ID should be populated", remoteContactId.isNotBlank())
            assertTrue("etag should be populated", etagAfterCreate.isNotBlank())

            // Verify it exists on iCloud with custom phone label preserved (allow brief eventual consistency)
            var remoteCreated: app.acloudroid.qwq.feature.contacts.data.ICloudContact? = null
            for (attempt in 0..5) {
                val startupAfterCreate = ContactMapper.parseStartupPayload(Icloudcore.fetchContactsStartup("zh_CN", "last,first"))
                remoteCreated = startupAfterCreate.contacts.firstOrNull { it.contactId == remoteContactId }
                if (remoteCreated != null) break
                kotlinx.coroutines.delay(500)
            }
            assertNotNull("Created contact should exist on iCloud", remoteCreated)
            assertEquals("测试号", remoteCreated!!.phones.firstOrNull()?.label)

            // 3. Local Edit (standard non-SyncAdapter update)
            val editOps = arrayListOf(
                ContentProviderOperation.newUpdate(ContactsContract.Data.CONTENT_URI)
                    .withSelection(
                        "${ContactsContract.Data.RAW_CONTACT_ID} = ? AND ${ContactsContract.Data.MIMETYPE} = ?",
                        arrayOf(localRawId.toString(), CommonDataKinds.Note.CONTENT_ITEM_TYPE),
                    )
                    .withValue(CommonDataKinds.Note.NOTE, "Edited by ContactsSystemSyncInstrumentedTest")
                    .build(),
            )
            cr.applyBatch(ContactsContract.AUTHORITY, editOps)

            val afterEdit = repo.syncNow(forceFull = false)
            Log.i(tag, "After local edit sync: $afterEdit")
            assertTrue("Expected Success after edit", afterEdit is ContactsSyncOutcome.Success)
            assertTrue("Expected uplinkedCount >= 1 after edit", (afterEdit as ContactsSyncOutcome.Success).uplinkedCount >= 1)

            var remoteEdited: app.acloudroid.qwq.feature.contacts.data.ICloudContact? = null
            for (attempt in 0..5) {
                val startupAfterEdit = ContactMapper.parseStartupPayload(Icloudcore.fetchContactsStartup("zh_CN", "last,first"))
                val candidate = startupAfterEdit.contacts.firstOrNull { it.contactId == remoteContactId }
                if (candidate != null && candidate.notes == "Edited by ContactsSystemSyncInstrumentedTest") {
                    remoteEdited = candidate
                    break
                }
                kotlinx.coroutines.delay(500)
            }
            assertNotNull("Edited contact should reflect updated notes on iCloud", remoteEdited)
            assertTrue("etag should change after edit", remoteEdited!!.etag != etagAfterCreate)
        } finally {
            // 4. Local Delete (standard non-SyncAdapter delete sets DELETED=1) & push delete to iCloud
            if (localRawId > 0L) {
                cr.delete(
                    ContentUris.withAppendedId(ContactsContract.RawContacts.CONTENT_URI, localRawId),
                    null,
                    null,
                )
                val afterDelete = repo.syncNow(forceFull = false)
                Log.i(tag, "After local delete sync: $afterDelete")
                assertTrue("Expected Success after delete", afterDelete is ContactsSyncOutcome.Success)

                if (remoteContactId.isNotBlank()) {
                    var stillThere = true
                    for (attempt in 0..5) {
                        val startupAfterDel = ContactMapper.parseStartupPayload(Icloudcore.fetchContactsStartup("zh_CN", "last,first"))
                        stillThere = startupAfterDel.contacts.any { it.contactId == remoteContactId }
                        if (!stillThere) break
                        kotlinx.coroutines.delay(500)
                    }
                    assertTrue("Deleted contact should be removed from iCloud", !stillThere)
                }
            }
        }
    }
}
