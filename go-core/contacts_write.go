package icloudcore

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
)

// ContactUpsertResult is returned by UpsertContact.
type ContactUpsertResult struct {
	ResultBase
	Contact   *ContactDTO `json:"contact,omitempty"`
	SyncToken string      `json:"syncToken,omitempty"`
	PrefToken string      `json:"prefToken,omitempty"`
}

// ContactDeleteItem identifies a contact to delete in DeleteContacts.
type ContactDeleteItem struct {
	ContactID string `json:"contactId"`
	Etag      string `json:"etag"`
}

// ContactsDeleteResult is returned by DeleteContacts.
type ContactsDeleteResult struct {
	ResultBase
	DeletedContactIDs []string `json:"deletedContactIds"`
	SyncToken         string   `json:"syncToken,omitempty"`
	PrefToken         string   `json:"prefToken,omitempty"`
}

// ContactGroupUpsertResult is returned by UpsertContactGroup.
type ContactGroupUpsertResult struct {
	ResultBase
	Group     *ContactGroupDTO `json:"group,omitempty"`
	SyncToken string           `json:"syncToken,omitempty"`
	PrefToken string           `json:"prefToken,omitempty"`
}

// ContactGroupDeleteResult is returned by DeleteContactGroup.
type ContactGroupDeleteResult struct {
	ResultBase
	DeletedGroupIDs []string `json:"deletedGroupIds"`
	SyncToken       string   `json:"syncToken,omitempty"`
	PrefToken       string   `json:"prefToken,omitempty"`
}

// UpsertContact creates (POST) or updates (POST ?method=PUT) a contact in iCloud Contacts.
//
// Because contactsws PUT uses full-card replacement semantics (verified in K0), updates merge
// edited Android fields onto `baseRawCardJSON` (or a freshly fetched server card if absent) so
// Apple-specific fields like `photo`, `profiles`, `whitelisted`, and `nonGregorianBirthday` are
// preserved intact.
func UpsertContact(contactJSON, baseRawCardJSON, syncToken, prefToken, locale, order string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(ContactUpsertResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"),
		})
		return string(b)
	}
	res := s.upsertContactInternal(contactJSON, baseRawCardJSON, syncToken, prefToken, locale, order)
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) upsertContactInternal(contactJSON, baseRawCardJSON, syncToken, prefToken, locale, order string) ContactUpsertResult {
	contactsURL, dsid, clientID := s.contactsEndpoint()
	if contactsURL == "" {
		return ContactUpsertResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "ContactswsURL is not set")}
	}

	var dto ContactDTO
	if err := json.Unmarshal([]byte(contactJSON), &dto); err != nil {
		return ContactUpsertResult{ResultBase: failBase(ErrCodeParse, 0, "Invalid contact payload: "+err.Error())}
	}

	if strings.TrimSpace(dto.ContactID) == "" {
		dto.ContactID = strings.ToUpper(generateClientID())
	}

	// Ensure we have fresh syncToken/prefToken before mutating.
	if strings.TrimSpace(syncToken) == "" || strings.TrimSpace(prefToken) == "" {
		st := s.fetchContactsStartupInternal(locale, order)
		if !st.Success {
			return ContactUpsertResult{ResultBase: st.ResultBase}
		}
		syncToken = st.SyncToken
		prefToken = st.PrefToken
		if strings.TrimSpace(baseRawCardJSON) == "" && strings.TrimSpace(dto.Etag) != "" {
			for _, existing := range st.Contacts {
				if existing.ContactID == dto.ContactID {
					baseRawCardJSON = existing.RawCardJSON
					if dto.Etag == "" {
						dto.Etag = existing.Etag
					}
					break
				}
			}
		}
	}

	isUpdate := strings.TrimSpace(dto.Etag) != ""
	cardMap := map[string]interface{}{}
	if isUpdate {
		rawBase := strings.TrimSpace(baseRawCardJSON)
		if rawBase == "" {
			if fetched, ok := s.fetchRawContactByID(contactsURL, dsid, clientID, dto.ContactID, locale, order, prefToken, syncToken); ok {
				rawBase = fetched
			}
		}
		if rawBase != "" {
			_ = json.Unmarshal([]byte(rawBase), &cardMap)
		}
	}

	mergeContactDTOIntoCardMap(cardMap, dto, isUpdate)

	bodyBytes, err := json.Marshal(map[string]interface{}{
		"contacts": []interface{}{cardMap},
	})
	if err != nil {
		return ContactUpsertResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())}
	}

	methodParam := ""
	if isUpdate {
		methodParam = "PUT"
	}
	endpoint := contactsURL + "/co/contacts/card?" + buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, methodParam)

	req, err := s.NewRequest(http.MethodPost, endpoint, string(bodyBytes))
	if err != nil {
		return ContactUpsertResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	req.Header.Set("Content-Type", "text/plain;charset=UTF-8")

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactUpsertResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	respBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return ContactUpsertResult{ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, err.Error())}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(respBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return ContactUpsertResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)),
		}
	}

	var wire struct {
		SyncToken string            `json:"syncToken"`
		PrefToken string            `json:"prefToken"`
		Contacts  []json.RawMessage `json:"contacts"`
	}
	if err := json.Unmarshal(respBytes, &wire); err != nil {
		return ContactUpsertResult{
			ResultBase: failBase(ErrCodeParse, resp.StatusCode, "Failed to parse upsert response: "+err.Error()),
		}
	}

	var outContact *ContactDTO
	for _, raw := range wire.Contacts {
		parsed, err := parseRawContactCard(raw)
		if err == nil && (parsed.ContactID == dto.ContactID || outContact == nil) {
			c := parsed
			outContact = &c
			if parsed.ContactID == dto.ContactID {
				break
			}
		}
	}
	if outContact == nil {
		c := dto
		outContact = &c
	}

	return ContactUpsertResult{
		ResultBase: okBase(),
		Contact:    outContact,
		SyncToken:  firstNonEmpty(wire.SyncToken, syncToken),
		PrefToken:  firstNonEmpty(wire.PrefToken, prefToken),
	}
}

func (s *Session) fetchRawContactByID(contactsURL, dsid, clientID, contactID, locale, order, prefToken, syncToken string) (string, bool) {
	endpoint := contactsURL + "/co/contacts/card?" + buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, "")
	req, err := s.NewRequest(http.MethodGet, endpoint, "")
	if err != nil {
		return "", false
	}
	resp, err := s.Client.Do(req)
	if err != nil {
		return "", false
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return "", false
	}
	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return "", false
	}
	var wire struct {
		Contacts []json.RawMessage `json:"contacts"`
	}
	if err := json.Unmarshal(bodyBytes, &wire); err != nil {
		return "", false
	}
	for _, raw := range wire.Contacts {
		var head struct {
			ContactID string `json:"contactId"`
		}
		if json.Unmarshal(raw, &head) == nil && head.ContactID == contactID {
			return string(raw), true
		}
	}
	return "", false
}

func setOrDeleteString(m map[string]interface{}, key, val string) {
	if strings.TrimSpace(val) == "" {
		delete(m, key)
	} else {
		m[key] = val
	}
}

func mergeContactDTOIntoCardMap(m map[string]interface{}, dto ContactDTO, isUpdate bool) {
	// Strip server-computed read-only fields that shouldn't be echoed stale, while strictly keeping
	// `photo`, `profiles`, `whitelisted`, `isGuardianApproved`, `nonGregorianBirthday`, etc.
	delete(m, "normalized")
	delete(m, "dateCreated")
	delete(m, "dateModified")

	m["contactId"] = dto.ContactID
	if isUpdate && strings.TrimSpace(dto.Etag) != "" {
		m["etag"] = dto.Etag
	} else if !isUpdate {
		delete(m, "etag")
	}

	m["isCompany"] = dto.IsCompany
	setOrDeleteString(m, "firstName", dto.FirstName)
	setOrDeleteString(m, "lastName", dto.LastName)
	setOrDeleteString(m, "middleName", dto.MiddleName)
	setOrDeleteString(m, "prefix", dto.Prefix)
	setOrDeleteString(m, "suffix", dto.Suffix)
	setOrDeleteString(m, "phoneticFirstName", dto.PhoneticFirstName)
	setOrDeleteString(m, "phoneticLastName", dto.PhoneticLastName)
	setOrDeleteString(m, "nickName", dto.NickName)
	setOrDeleteString(m, "companyName", dto.CompanyName)
	setOrDeleteString(m, "department", dto.Department)
	setOrDeleteString(m, "jobTitle", dto.JobTitle)
	setOrDeleteString(m, "notes", dto.Notes)

	if strings.TrimSpace(dto.Birthday) != "" {
		m["birthday"] = dto.Birthday
		if dto.IsBirthdayYearless {
			m["isBirthdayYearless"] = true
		} else {
			delete(m, "isBirthdayYearless")
		}
	} else {
		delete(m, "birthday")
		delete(m, "isBirthdayYearless")
	}

	if len(dto.Phones) > 0 {
		m["phones"] = dto.Phones
	} else {
		delete(m, "phones")
	}
	if len(dto.EmailAddresses) > 0 {
		m["emailAddresses"] = dto.EmailAddresses
	} else {
		delete(m, "emailAddresses")
	}
	if len(dto.StreetAddresses) > 0 {
		m["streetAddresses"] = dto.StreetAddresses
	} else {
		delete(m, "streetAddresses")
	}
	if len(dto.Dates) > 0 {
		m["dates"] = dto.Dates
	} else {
		delete(m, "dates")
	}
	if len(dto.URLs) > 0 {
		m["urls"] = dto.URLs
	} else {
		delete(m, "urls")
	}
	if len(dto.RelatedNames) > 0 {
		m["relatedNames"] = dto.RelatedNames
	} else {
		delete(m, "relatedNames")
	}
	if len(dto.IMs) > 0 {
		m["IMs"] = dto.IMs
	} else {
		delete(m, "IMs")
	}

	if dto.ProfilesManaged || len(dto.Profiles) > 0 {
		mergedProfiles := mergeProfilesPreservingAppleInternal(m["profiles"], dto.Profiles)
		if len(mergedProfiles) > 0 {
			m["profiles"] = mergedProfiles
		} else {
			delete(m, "profiles")
		}
	}

	if strings.TrimSpace(dto.PhotoDataURL) != "" {
		photoObj := map[string]interface{}{
			"url": strings.TrimSpace(dto.PhotoDataURL),
		}
		if dto.Photo != nil && dto.Photo.Crop != nil && dto.Photo.Crop.Width > 0 && dto.Photo.Crop.Height > 0 {
			photoObj["crop"] = map[string]int{
				"x":      dto.Photo.Crop.X,
				"y":      dto.Photo.Crop.Y,
				"width":  dto.Photo.Crop.Width,
				"height": dto.Photo.Crop.Height,
			}
		}
		m["photo"] = photoObj
	} else if dto.PhotoRemove {
		delete(m, "photo")
	}
}

// isAppleInternalProfileEntry returns true for Apple-internal `profiles[]` routing items
// (such as `x-apple:...` handles for FaceTime/iMessage/Game Center) that must never be
// projected to Android UI and must always be preserved untouched during Android edits.
func isAppleInternalProfileEntry(entry map[string]interface{}) bool {
	field, _ := entry["field"].(string)
	label, _ := entry["label"].(string)
	trimmedField := strings.TrimSpace(field)
	trimmedLabel := strings.TrimSpace(label)
	lowerField := strings.ToLower(trimmedField)
	if strings.HasPrefix(lowerField, "x-apple:") {
		return true
	}
	if trimmedLabel == "" && !strings.HasPrefix(lowerField, "http://") && !strings.HasPrefix(lowerField, "https://") {
		return true
	}
	return false
}

func mergeProfilesPreservingAppleInternal(existingRaw interface{}, incoming []ContactProfileDTO) []interface{} {
	merged := make([]interface{}, 0, len(incoming))
	if existingSlice, ok := existingRaw.([]interface{}); ok {
		for _, item := range existingSlice {
			if em, ok := item.(map[string]interface{}); ok && isAppleInternalProfileEntry(em) {
				merged = append(merged, em)
			}
		}
	}
	for _, p := range incoming {
		entry := map[string]interface{}{}
		if strings.TrimSpace(p.Field) != "" {
			entry["field"] = strings.TrimSpace(p.Field)
		}
		if strings.TrimSpace(p.Label) != "" {
			entry["label"] = strings.TrimSpace(p.Label)
		}
		if strings.TrimSpace(p.User) != "" {
			entry["user"] = strings.TrimSpace(p.User)
		}
		if strings.TrimSpace(p.Service) != "" {
			entry["service"] = strings.TrimSpace(p.Service)
		}
		if strings.TrimSpace(p.UserIdentifier) != "" {
			entry["userIdentifier"] = strings.TrimSpace(p.UserIdentifier)
		}
		if len(entry) > 0 {
			merged = append(merged, entry)
		}
	}
	return merged
}

// DeleteContacts deletes one or more contacts via POST /co/contacts/card?method=DELETE.
func DeleteContacts(itemsJSON, syncToken, prefToken, locale, order string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(ContactsDeleteResult{
			ResultBase:        failBase(ErrCodeAuthExpired, 0, "No active session"),
			DeletedContactIDs: []string{},
		})
		return string(b)
	}
	res := s.deleteContactsInternal(itemsJSON, syncToken, prefToken, locale, order)
	if res.DeletedContactIDs == nil {
		res.DeletedContactIDs = []string{}
	}
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) deleteContactsInternal(itemsJSON, syncToken, prefToken, locale, order string) ContactsDeleteResult {
	contactsURL, dsid, clientID := s.contactsEndpoint()
	if contactsURL == "" {
		return ContactsDeleteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "ContactswsURL is not set")}
	}

	var items []ContactDeleteItem
	if err := json.Unmarshal([]byte(itemsJSON), &items); err != nil {
		return ContactsDeleteResult{ResultBase: failBase(ErrCodeParse, 0, "Invalid delete items: "+err.Error())}
	}
	if len(items) == 0 {
		return ContactsDeleteResult{
			ResultBase:        okBase(),
			DeletedContactIDs: []string{},
			SyncToken:         syncToken,
			PrefToken:         prefToken,
		}
	}

	if strings.TrimSpace(syncToken) == "" || strings.TrimSpace(prefToken) == "" {
		st := s.fetchContactsStartupInternal(locale, order)
		if !st.Success {
			return ContactsDeleteResult{ResultBase: st.ResultBase}
		}
		syncToken = st.SyncToken
		prefToken = st.PrefToken
	}

	payload, _ := json.Marshal(map[string]interface{}{
		"contacts": items,
	})
	endpoint := contactsURL + "/co/contacts/card?" + buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, "DELETE")
	req, err := s.NewRequest(http.MethodPost, endpoint, string(payload))
	if err != nil {
		return ContactsDeleteResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	req.Header.Set("Content-Type", "text/plain;charset=UTF-8")

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactsDeleteResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	respBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return ContactsDeleteResult{ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, err.Error())}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(respBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return ContactsDeleteResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)),
		}
	}

	var wire struct {
		SyncToken string `json:"syncToken"`
		PrefToken string `json:"prefToken"`
		Deletes   struct {
			ContactIDs []string `json:"contactIds"`
		} `json:"deletes"`
	}
	_ = json.Unmarshal(respBytes, &wire)
	deleted := wire.Deletes.ContactIDs
	if deleted == nil {
		deleted = make([]string, 0, len(items))
		for _, it := range items {
			deleted = append(deleted, it.ContactID)
		}
	}

	return ContactsDeleteResult{
		ResultBase:        okBase(),
		DeletedContactIDs: deleted,
		SyncToken:         firstNonEmpty(wire.SyncToken, syncToken),
		PrefToken:         firstNonEmpty(wire.PrefToken, prefToken),
	}
}

// UpsertContactGroup creates or updates an iCloud Contacts group via POST /co/groups/card.
func UpsertContactGroup(groupJSON, syncToken, prefToken, locale, order string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(ContactGroupUpsertResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"),
		})
		return string(b)
	}
	res := s.upsertContactGroupInternal(groupJSON, syncToken, prefToken, locale, order)
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) upsertContactGroupInternal(groupJSON, syncToken, prefToken, locale, order string) ContactGroupUpsertResult {
	contactsURL, dsid, clientID := s.contactsEndpoint()
	if contactsURL == "" {
		return ContactGroupUpsertResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "ContactswsURL is not set")}
	}

	var dto ContactGroupDTO
	if err := json.Unmarshal([]byte(groupJSON), &dto); err != nil {
		return ContactGroupUpsertResult{ResultBase: failBase(ErrCodeParse, 0, "Invalid group payload: "+err.Error())}
	}
	if strings.TrimSpace(dto.GroupID) == "" {
		dto.GroupID = strings.ToUpper(generateClientID())
	}
	if dto.ContactIDs == nil {
		dto.ContactIDs = []string{}
	}

	if strings.TrimSpace(syncToken) == "" || strings.TrimSpace(prefToken) == "" {
		st := s.fetchContactsStartupInternal(locale, order)
		if !st.Success {
			return ContactGroupUpsertResult{ResultBase: st.ResultBase}
		}
		syncToken = st.SyncToken
		prefToken = st.PrefToken
	}

	isUpdate := strings.TrimSpace(dto.Etag) != ""
	groupMap := map[string]interface{}{
		"groupId":    dto.GroupID,
		"name":       dto.Name,
		"contactIds": dto.ContactIDs,
	}
	methodParam := ""
	if isUpdate {
		groupMap["etag"] = dto.Etag
		methodParam = "PUT"
	}

	payload, _ := json.Marshal(map[string]interface{}{
		"groups": []interface{}{groupMap},
	})
	endpoint := contactsURL + "/co/groups/card?" + buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, methodParam)
	req, err := s.NewRequest(http.MethodPost, endpoint, string(payload))
	if err != nil {
		return ContactGroupUpsertResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	req.Header.Set("Content-Type", "text/plain;charset=UTF-8")

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactGroupUpsertResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	respBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return ContactGroupUpsertResult{ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, err.Error())}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(respBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return ContactGroupUpsertResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)),
		}
	}

	var wire struct {
		SyncToken string            `json:"syncToken"`
		PrefToken string            `json:"prefToken"`
		Groups    []ContactGroupDTO `json:"groups"`
	}
	_ = json.Unmarshal(respBytes, &wire)

	var outGroup *ContactGroupDTO
	for _, g := range wire.Groups {
		if g.GroupID == dto.GroupID || outGroup == nil {
			cp := g
			if cp.ContactIDs == nil {
				cp.ContactIDs = []string{}
			}
			outGroup = &cp
			if g.GroupID == dto.GroupID {
				break
			}
		}
	}
	if outGroup == nil {
		cp := dto
		outGroup = &cp
	}

	return ContactGroupUpsertResult{
		ResultBase: okBase(),
		Group:      outGroup,
		SyncToken:  firstNonEmpty(wire.SyncToken, syncToken),
		PrefToken:  firstNonEmpty(wire.PrefToken, prefToken),
	}
}

// DeleteContactGroup deletes an iCloud Contacts group via POST /co/groups/card?method=DELETE.
func DeleteContactGroup(groupID, etag, syncToken, prefToken, locale, order string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(ContactGroupDeleteResult{
			ResultBase:      failBase(ErrCodeAuthExpired, 0, "No active session"),
			DeletedGroupIDs: []string{},
		})
		return string(b)
	}
	res := s.deleteContactGroupInternal(groupID, etag, syncToken, prefToken, locale, order)
	if res.DeletedGroupIDs == nil {
		res.DeletedGroupIDs = []string{}
	}
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) deleteContactGroupInternal(groupID, etag, syncToken, prefToken, locale, order string) ContactGroupDeleteResult {
	contactsURL, dsid, clientID := s.contactsEndpoint()
	if contactsURL == "" {
		return ContactGroupDeleteResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "ContactswsURL is not set")}
	}
	if strings.TrimSpace(groupID) == "" {
		return ContactGroupDeleteResult{ResultBase: failBase(ErrCodeParse, 0, "groupId is required")}
	}

	if strings.TrimSpace(syncToken) == "" || strings.TrimSpace(prefToken) == "" {
		st := s.fetchContactsStartupInternal(locale, order)
		if !st.Success {
			return ContactGroupDeleteResult{ResultBase: st.ResultBase}
		}
		syncToken = st.SyncToken
		prefToken = st.PrefToken
	}

	payload, _ := json.Marshal(map[string]interface{}{
		"groups": []interface{}{
			map[string]string{"groupId": groupID, "etag": etag},
		},
	})
	endpoint := contactsURL + "/co/groups/card?" + buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, "DELETE")
	req, err := s.NewRequest(http.MethodPost, endpoint, string(payload))
	if err != nil {
		return ContactGroupDeleteResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	req.Header.Set("Content-Type", "text/plain;charset=UTF-8")

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactGroupDeleteResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()
	s.ExtractAndSaveCookies(resp)

	respBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return ContactGroupDeleteResult{ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, err.Error())}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(respBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return ContactGroupDeleteResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)),
		}
	}

	var wire struct {
		SyncToken string `json:"syncToken"`
		PrefToken string `json:"prefToken"`
		Deletes   struct {
			GroupIDs []string `json:"groupIds"`
		} `json:"deletes"`
	}
	_ = json.Unmarshal(respBytes, &wire)
	deleted := wire.Deletes.GroupIDs
	if deleted == nil {
		deleted = []string{groupID}
	}

	return ContactGroupDeleteResult{
		ResultBase:      okBase(),
		DeletedGroupIDs: deleted,
		SyncToken:       firstNonEmpty(wire.SyncToken, syncToken),
		PrefToken:       firstNonEmpty(wire.PrefToken, prefToken),
	}
}

func firstNonEmpty(a, b string) string {
	if strings.TrimSpace(a) != "" {
		return a
	}
	return b
}
