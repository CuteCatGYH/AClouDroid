package icloudcore

import (
	"bytes"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strings"
)

// ContactLabeledValueDTO represents a standard `{label, field}` entry (phones, emails, urls, dates, relatedNames).
type ContactLabeledValueDTO struct {
	Label string `json:"label"`
	Field string `json:"field"`
}

// ContactStreetAddressFieldDTO holds structured postal address sub-fields.
type ContactStreetAddressFieldDTO struct {
	Street      string `json:"street,omitempty"`
	SubLocality string `json:"subLocality,omitempty"`
	City        string `json:"city,omitempty"`
	State       string `json:"state,omitempty"`
	PostalCode  string `json:"postalCode,omitempty"`
	Country     string `json:"country,omitempty"`
	CountryCode string `json:"countryCode,omitempty"`
}

// ContactStreetAddressDTO represents a single entry in `streetAddresses[]`.
type ContactStreetAddressDTO struct {
	Label string                       `json:"label"`
	Field ContactStreetAddressFieldDTO `json:"field"`
}

// ContactIMFieldDTO holds `IMService` and `userName` inside `IMs[].field`.
type ContactIMFieldDTO struct {
	IMService string `json:"IMService,omitempty"`
	UserName  string `json:"userName,omitempty"`
}

// ContactIMDTO represents an instant messaging handle in `IMs[]`.
type ContactIMDTO struct {
	Label string            `json:"label"`
	Field ContactIMFieldDTO `json:"field"`
}

// ContactProfileDTO represents a social profile entry in `profiles[]`
// (e.g. Twitter, Facebook, Weibo, as well as Apple-internal `x-apple:` routing entries).
type ContactProfileDTO struct {
	Label          string `json:"label,omitempty"`
	Field          string `json:"field,omitempty"`
	User           string `json:"user,omitempty"`
	Service        string `json:"service,omitempty"`
	UserIdentifier string `json:"userIdentifier,omitempty"`
}

// ContactPhotoCropDTO holds crop coordinates returned by iCloud Contacts.
type ContactPhotoCropDTO struct {
	X      int `json:"x"`
	Y      int `json:"y"`
	Width  int `json:"width"`
	Height int `json:"height"`
}

// ContactPhotoDTO represents `photo` metadata on a contact card.
type ContactPhotoDTO struct {
	Signature string               `json:"signature,omitempty"`
	URL       string               `json:"url,omitempty"`
	Crop      *ContactPhotoCropDTO `json:"crop,omitempty"`
}

// ContactDTO represents a normalized iCloud Contact card.
// RawCardJSON holds the original JSON object from iCloud so updates can merge cleanly without
// wiping out Apple-specific fields (photo, profiles, whitelisted, nonGregorianBirthday, etc.).
type ContactDTO struct {
	ContactID          string                    `json:"contactId"`
	Etag               string                    `json:"etag,omitempty"`
	FirstName          string                    `json:"firstName,omitempty"`
	LastName           string                    `json:"lastName,omitempty"`
	MiddleName         string                    `json:"middleName,omitempty"`
	Prefix             string                    `json:"prefix,omitempty"`
	Suffix             string                    `json:"suffix,omitempty"`
	PhoneticFirstName  string                    `json:"phoneticFirstName,omitempty"`
	PhoneticLastName   string                    `json:"phoneticLastName,omitempty"`
	NickName           string                    `json:"nickName,omitempty"`
	CompanyName        string                    `json:"companyName,omitempty"`
	Department         string                    `json:"department,omitempty"`
	JobTitle           string                    `json:"jobTitle,omitempty"`
	IsCompany          bool                      `json:"isCompany"`
	Birthday           string                    `json:"birthday,omitempty"`
	IsBirthdayYearless bool                      `json:"isBirthdayYearless,omitempty"`
	Notes              string                    `json:"notes,omitempty"`
	Phones             []ContactLabeledValueDTO  `json:"phones,omitempty"`
	EmailAddresses     []ContactLabeledValueDTO  `json:"emailAddresses,omitempty"`
	StreetAddresses    []ContactStreetAddressDTO `json:"streetAddresses,omitempty"`
	Dates              []ContactLabeledValueDTO  `json:"dates,omitempty"`
	URLs               []ContactLabeledValueDTO  `json:"urls,omitempty"`
	RelatedNames       []ContactLabeledValueDTO  `json:"relatedNames,omitempty"`
	IMs                []ContactIMDTO            `json:"IMs,omitempty"`
	Profiles           []ContactProfileDTO       `json:"profiles,omitempty"`
	ProfilesManaged    bool                      `json:"profilesManaged,omitempty"`
	Photo              *ContactPhotoDTO          `json:"photo,omitempty"`
	PhotoDataURL       string                    `json:"photoDataUrl,omitempty"`
	PhotoRemove        bool                      `json:"photoRemove,omitempty"`
	RawCardJSON        string                    `json:"rawCardJson,omitempty"`
}

// ContactGroupDTO represents an iCloud Contacts group (`groups[]`).
type ContactGroupDTO struct {
	GroupID    string   `json:"groupId"`
	Name       string   `json:"name"`
	Etag       string   `json:"etag,omitempty"`
	ContactIDs []string `json:"contactIds,omitempty"`
}

// ContactsStartupResult is the JSON envelope returned by FetchContactsStartup.
type ContactsStartupResult struct {
	ResultBase
	SyncToken string            `json:"syncToken,omitempty"`
	PrefToken string            `json:"prefToken,omitempty"`
	MeCardID  string            `json:"meCardId,omitempty"`
	Contacts  []ContactDTO      `json:"contacts"`
	Groups    []ContactGroupDTO `json:"groups"`
}

// ContactsChangesetResult is the JSON envelope returned by CheckContactsChangeset.
type ContactsChangesetResult struct {
	ResultBase
	HasChanges   bool   `json:"hasChanges"`
	NeedFullSync bool   `json:"needFullSync"`
	SyncToken    string `json:"syncToken,omitempty"`
	PrefToken    string `json:"prefToken,omitempty"`
}

// ContactPhotoFetchResult is the JSON envelope returned by FetchContactPhotoBase64.
type ContactPhotoFetchResult struct {
	ResultBase
	ImageBase64 string `json:"imageBase64,omitempty"`
	ContentType string `json:"contentType,omitempty"`
	ByteCount   int    `json:"byteCount,omitempty"`
}

func marshalContactsStartupResult(res ContactsStartupResult) string {
	if res.Contacts == nil {
		res.Contacts = []ContactDTO{}
	}
	if res.Groups == nil {
		res.Groups = []ContactGroupDTO{}
	}
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) contactsEndpoint() (string, string, string) {
	s.mu.RLock()
	contactsURL := s.ContactswsURL
	dsid := s.DSID
	clientID := s.ClientID
	accountInfo := s.AccountInfoJSON
	s.mu.RUnlock()

	if contactsURL == "" && accountInfo != "" {
		contactsURL = contactsEndpointFromAccountInfo(accountInfo)
		if contactsURL != "" {
			s.mu.Lock()
			if s.ContactswsURL == "" {
				s.ContactswsURL = contactsURL
			}
			s.mu.Unlock()
		}
	}
	if clientID == "" {
		clientID = strings.ToUpper(generateClientID())
	}
	return strings.TrimRight(contactsURL, "/"), dsid, clientID
}

func contactsEndpointFromAccountInfo(accountInfoJSON string) string {
	if accountInfoJSON == "" {
		return ""
	}
	var resp ValidateResponse
	if err := json.Unmarshal([]byte(accountInfoJSON), &resp); err != nil {
		return ""
	}
	if ws, ok := resp.Webservices["contacts"]; ok {
		return normalizeDrivewsURL(ws.URL)
	}
	return ""
}

func buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, method string) string {
	if strings.TrimSpace(locale) == "" {
		locale = "zh_CN"
	}
	if strings.TrimSpace(order) == "" {
		order = "last,first"
	}
	q := url.Values{}
	q.Set("clientBuildNumber", "2422Hotfix23")
	q.Set("clientMasteringNumber", "2422Hotfix23")
	q.Set("clientId", clientID)
	q.Set("clientVersion", "2.1")
	if dsid != "" {
		q.Set("dsid", dsid)
	}
	q.Set("locale", locale)
	q.Set("order", order)
	if strings.TrimSpace(prefToken) != "" {
		q.Set("prefToken", prefToken)
	}
	if strings.TrimSpace(syncToken) != "" {
		q.Set("syncToken", syncToken)
	}
	if strings.TrimSpace(method) != "" {
		q.Set("method", method)
	}
	return q.Encode()
}

func parseRawContactCard(raw json.RawMessage) (ContactDTO, error) {
	var dto ContactDTO
	if err := json.Unmarshal(raw, &dto); err != nil {
		return dto, err
	}
	// Preserve exact compacted raw JSON for lossless merge on future PUT updates.
	var compact bytes.Buffer
	if err := json.Compact(&compact, raw); err == nil {
		dto.RawCardJSON = compact.String()
	} else {
		dto.RawCardJSON = string(bytes.TrimSpace(raw))
	}
	return dto, nil
}

// FetchContactsStartup fetches all iCloud contacts, groups, and sync tokens via GET /co/startup.
func FetchContactsStartup(locale, order string) string {
	s := GetSession()
	if s == nil {
		return marshalContactsStartupResult(ContactsStartupResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"),
		})
	}
	return marshalContactsStartupResult(s.fetchContactsStartupInternal(locale, order))
}

func (s *Session) fetchContactsStartupInternal(locale, order string) ContactsStartupResult {
	contactsURL, dsid, clientID := s.contactsEndpoint()
	if contactsURL == "" {
		return ContactsStartupResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "ContactswsURL is not set"),
		}
	}

	endpoint := contactsURL + "/co/startup?" + buildContactsQuery(dsid, clientID, locale, order, "", "", "")
	req, err := s.NewRequest(http.MethodGet, endpoint, "")
	if err != nil {
		return ContactsStartupResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactsStartupResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return ContactsStartupResult{
			ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, "Failed to read response body: "+err.Error()),
		}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(bodyBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return ContactsStartupResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)),
		}
	}

	var wire struct {
		SyncToken string            `json:"syncToken"`
		PrefToken string            `json:"prefToken"`
		MeCardID  string            `json:"meCardId"`
		Contacts  []json.RawMessage `json:"contacts"`
		Groups    []ContactGroupDTO `json:"groups"`
	}
	if err := json.Unmarshal(bodyBytes, &wire); err != nil {
		return ContactsStartupResult{
			ResultBase: failBase(ErrCodeParse, resp.StatusCode, "Failed to parse contacts startup JSON: "+err.Error()),
		}
	}

	contacts := make([]ContactDTO, 0, len(wire.Contacts))
	for _, raw := range wire.Contacts {
		dto, err := parseRawContactCard(raw)
		if err != nil {
			continue
		}
		if strings.TrimSpace(dto.ContactID) == "" {
			continue
		}
		contacts = append(contacts, dto)
	}

	groups := make([]ContactGroupDTO, 0, len(wire.Groups))
	for _, g := range wire.Groups {
		if strings.TrimSpace(g.GroupID) == "" {
			continue
		}
		if g.ContactIDs == nil {
			g.ContactIDs = []string{}
		}
		groups = append(groups, g)
	}

	return ContactsStartupResult{
		ResultBase: okBase(),
		SyncToken:  wire.SyncToken,
		PrefToken:  wire.PrefToken,
		MeCardID:   wire.MeCardID,
		Contacts:   contacts,
		Groups:     groups,
	}
}

// CheckContactsChangeset probes POST /co/changeset to detect whether any remote changes occurred.
// Returns hasChanges=false on `HTTP 200 {}` (zero-bandwidth idle poll), or needFullSync=true on
// `HTTP 420 Invalid sync token` / non-empty delta response.
func CheckContactsChangeset(syncToken, prefToken, locale, order string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(ContactsChangesetResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"),
		})
		return string(b)
	}
	res := s.checkContactsChangesetInternal(syncToken, prefToken, locale, order)
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) checkContactsChangesetInternal(syncToken, prefToken, locale, order string) ContactsChangesetResult {
	contactsURL, dsid, clientID := s.contactsEndpoint()
	if contactsURL == "" {
		return ContactsChangesetResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "ContactswsURL is not set"),
		}
	}
	if strings.TrimSpace(syncToken) == "" || strings.TrimSpace(prefToken) == "" {
		return ContactsChangesetResult{
			ResultBase:   okBase(),
			HasChanges:   true,
			NeedFullSync: true,
		}
	}

	endpoint := contactsURL + "/co/changeset?" + buildContactsQuery(dsid, clientID, locale, order, prefToken, syncToken, "")
	req, err := s.NewRequest(http.MethodPost, endpoint, "")
	if err != nil {
		return ContactsChangesetResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	req.Header.Set("Content-Type", "text/plain;charset=UTF-8")

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactsChangesetResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return ContactsChangesetResult{
			ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, "Failed to read changeset response: "+err.Error()),
		}
	}

	// K0 real-device verified: contactsws returns HTTP 420 ("Invalid sync token") when remote state
	// has moved ahead of syncToken (or token expired). Treat 420 as a clean full-sync trigger.
	if resp.StatusCode == 420 {
		return ContactsChangesetResult{
			ResultBase:   okBase(),
			HasChanges:   true,
			NeedFullSync: true,
		}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		preview := string(bodyBytes)
		if len(preview) > 256 {
			preview = preview[:256] + "..."
		}
		return ContactsChangesetResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("HTTP %d: %s", resp.StatusCode, preview)),
		}
	}

	trimmed := bytes.TrimSpace(bodyBytes)
	if len(trimmed) == 0 || string(trimmed) == "{}" {
		return ContactsChangesetResult{
			ResultBase:   okBase(),
			HasChanges:   false,
			NeedFullSync: false,
			SyncToken:    syncToken,
			PrefToken:    prefToken,
		}
	}

	var wire struct {
		SyncToken string `json:"syncToken"`
		PrefToken string `json:"prefToken"`
		ErrorCode int    `json:"errorCode"`
	}
	_ = json.Unmarshal(trimmed, &wire)
	if wire.ErrorCode == 420 {
		return ContactsChangesetResult{
			ResultBase:   okBase(),
			HasChanges:   true,
			NeedFullSync: true,
		}
	}

	return ContactsChangesetResult{
		ResultBase:   okBase(),
		HasChanges:   true,
		NeedFullSync: true,
		SyncToken:    wire.SyncToken,
		PrefToken:    wire.PrefToken,
	}
}

func (s *Session) isAllowedContactPhotoURL(rawURL string) bool {
	u, err := url.Parse(strings.TrimSpace(rawURL))
	if err != nil || u.Host == "" {
		return false
	}
	host := strings.ToLower(u.Hostname())
	// Always allow the same host as ContactswsURL (covers httptest.Server in unit tests).
	contactsURL, _, _ := s.contactsEndpoint()
	if contactsURL != "" {
		if cu, err := url.Parse(contactsURL); err == nil {
			if strings.EqualFold(cu.Hostname(), host) {
				return true
			}
		}
	}
	if u.Scheme != "https" {
		return false
	}
	return host == "icloud.com" ||
		strings.HasSuffix(host, ".icloud.com") ||
		host == "icloud.com.cn" ||
		strings.HasSuffix(host, ".icloud.com.cn") ||
		strings.HasSuffix(host, ".icloud-content.com") ||
		strings.HasSuffix(host, ".apple.com")
}

// FetchContactPhotoBase64 downloads a contact photo using the active iCloud Web Session cookies.
func FetchContactPhotoBase64(photoURL string) string {
	s := GetSession()
	if s == nil {
		b, _ := json.Marshal(ContactPhotoFetchResult{
			ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"),
		})
		return string(b)
	}
	res := s.fetchContactPhotoBase64Internal(photoURL)
	b, _ := json.Marshal(res)
	return string(b)
}

func (s *Session) fetchContactPhotoBase64Internal(photoURL string) ContactPhotoFetchResult {
	if !s.isAllowedContactPhotoURL(photoURL) {
		return ContactPhotoFetchResult{
			ResultBase: failBase(ErrCodeUnknown, 0, "Refused untrusted contact photo URL"),
		}
	}

	req, err := s.NewRequest(http.MethodGet, strings.TrimSpace(photoURL), "")
	if err != nil {
		return ContactPhotoFetchResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return ContactPhotoFetchResult{ResultBase: failBase(ClassifyNetErr(err), 0, err.Error())}
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	// Cap single contact photo read at 10 MB for safety.
	bodyBytes, err := io.ReadAll(io.LimitReader(resp.Body, 10*1024*1024))
	if err != nil {
		return ContactPhotoFetchResult{
			ResultBase: failBase(ErrCodeNetwork, resp.StatusCode, "Failed to read photo bytes: "+err.Error()),
		}
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		return ContactPhotoFetchResult{
			ResultBase: failBase(errCode, resp.StatusCode, fmt.Sprintf("Photo HTTP %d", resp.StatusCode)),
		}
	}

	return ContactPhotoFetchResult{
		ResultBase:  okBase(),
		ImageBase64: base64.StdEncoding.EncodeToString(bodyBytes),
		ContentType: resp.Header.Get("Content-Type"),
		ByteCount:   len(bodyBytes),
	}
}
