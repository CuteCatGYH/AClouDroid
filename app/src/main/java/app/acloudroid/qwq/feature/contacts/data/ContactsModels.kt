package app.acloudroid.qwq.feature.contacts.data

data class ContactLabeledValue(
    val label: String,
    val value: String,
)

data class ContactPostalAddress(
    val label: String,
    val street: String = "",
    val subLocality: String = "",
    val city: String = "",
    val state: String = "",
    val postalCode: String = "",
    val country: String = "",
    val countryCode: String = "",
)

data class ContactImHandle(
    val label: String,
    val service: String,
    val userName: String,
)

data class ContactSocialProfile(
    val label: String,
    val url: String = "",
    val user: String = "",
    val service: String = "",
    val userIdentifier: String = "",
)

data class ContactPhotoInfo(
    val signature: String,
    val url: String,
    val cropX: Int = 0,
    val cropY: Int = 0,
    val cropWidth: Int = 0,
    val cropHeight: Int = 0,
)

data class ICloudContact(
    val contactId: String,
    val etag: String = "",
    val firstName: String = "",
    val lastName: String = "",
    val middleName: String = "",
    val prefix: String = "",
    val suffix: String = "",
    val phoneticFirstName: String = "",
    val phoneticLastName: String = "",
    val nickName: String = "",
    val companyName: String = "",
    val department: String = "",
    val jobTitle: String = "",
    val isCompany: Boolean = false,
    val birthday: String = "",
    val isBirthdayYearless: Boolean = false,
    val notes: String = "",
    val phones: List<ContactLabeledValue> = emptyList(),
    val emailAddresses: List<ContactLabeledValue> = emptyList(),
    val streetAddresses: List<ContactPostalAddress> = emptyList(),
    val dates: List<ContactLabeledValue> = emptyList(),
    val urls: List<ContactLabeledValue> = emptyList(),
    val relatedNames: List<ContactLabeledValue> = emptyList(),
    val ims: List<ContactImHandle> = emptyList(),
    val profiles: List<ContactSocialProfile> = emptyList(),
    val photo: ContactPhotoInfo? = null,
    val photoDataUrl: String = "",
    val photoRemove: Boolean = false,
    val rawCardJson: String = "",
)

data class ICloudContactGroup(
    val groupId: String,
    val name: String,
    val etag: String = "",
    val contactIds: List<String> = emptyList(),
)

data class ContactsStartupPayload(
    val syncToken: String,
    val prefToken: String,
    val meCardId: String,
    val contacts: List<ICloudContact>,
    val groups: List<ICloudContactGroup>,
)

data class LocalDirtyContact(
    val rawContactId: Long,
    val contact: ICloudContact,
    val groupSourceIds: Set<String>,
    val localGroupIds: Set<Long> = emptySet(),
    val previousGroupSig: String = "",
    val existingPhotoSignature: String = "",
)

data class LocalDeletedContact(
    val rawContactId: Long,
    val contactId: String,
    val etag: String,
)

data class LocalDirtyGroup(
    val localGroupId: Long,
    val groupId: String,
    val etag: String,
    val name: String,
    val deleted: Boolean,
)

data class ContactsSyncUiState(
    val isSyncing: Boolean = false,
    val lastSyncTimeMs: Long = 0L,
    val syncedContactsCount: Int = 0,
    val syncedGroupsCount: Int = 0,
    val accountName: String = "",
    val lastError: String? = null,
)

sealed class ContactsSyncOutcome {
    data class Success(
        val contactsCount: Int,
        val groupsCount: Int,
        val insertedCount: Int,
        val updatedCount: Int,
        val deletedCount: Int,
        val uplinkedCount: Int,
    ) : ContactsSyncOutcome()

    data object PermissionMissing : ContactsSyncOutcome()
    data class AuthExpired(val message: String) : ContactsSyncOutcome()
    data class NetworkError(val message: String) : ContactsSyncOutcome()
    data object Disabled : ContactsSyncOutcome()
}
