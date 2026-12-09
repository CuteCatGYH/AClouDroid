package icloudcore

import (
	"encoding/base64"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func newContactsTestSession(t *testing.T, serverURL string) *Session {
	t.Helper()
	s, err := NewSession("X-APPLE-WEBAUTH-TOKEN=dummy", true)
	if err != nil {
		t.Fatalf("NewSession failed: %v", err)
	}
	s.DSID = "123456789"
	s.ContactswsURL = serverURL
	return s
}

func TestContactsStartupAndPhotoDownload(t *testing.T) {
	fakeJpeg := []byte{0xFF, 0xD8, 0xFF, 0xE0, 0x00, 0x10, 'J', 'F', 'I', 'F'}
	var server *httptest.Server
	server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/co/startup":
			if r.URL.Query().Get("order") != "last,first" || r.URL.Query().Get("locale") != "zh_CN" {
				http.Error(w, "missing order/locale", http.StatusBadRequest)
				return
			}
			w.Header().Set("Content-Type", "application/json")
			resp := map[string]interface{}{
				"syncToken": "SYNC_TOK_1",
				"prefToken": "PREF_TOK_1",
				"meCardId":  "ME-1",
				"groups": []interface{}{
					map[string]interface{}{
						"groupId":    "GRP-1",
						"name":       "家人",
						"etag":       "G1",
						"contactIds": []string{"C-1"},
					},
				},
				"contacts": []interface{}{
					map[string]interface{}{
						"contactId":         "C-1",
						"etag":              "E1",
						"firstName":         "三",
						"lastName":          "张",
						"phoneticFirstName": "san",
						"phoneticLastName":  "zhang",
						"companyName":       "AClouDroid",
						"isCompany":         false,
						"birthday":          "1998-06-15",
						"notes":             "测试备注",
						"whitelisted":       true,
						"phones": []interface{}{
							map[string]string{"label": "中国移动", "field": "+8613800138000"},
						},
						"emailAddresses": []interface{}{
							map[string]string{"label": "Gmail", "field": "test@gmail.com"},
						},
						"streetAddresses": []interface{}{
							map[string]interface{}{
								"label": "HOME",
								"field": map[string]string{
									"street":      "山东路 1 号",
									"subLocality": "市北区",
									"city":        "青岛市",
									"state":       "山东省",
									"postalCode":  "266000",
									"country":     "中国",
									"countryCode": "cn",
								},
							},
						},
						"IMs": []interface{}{
							map[string]interface{}{
								"label": "WeChat",
								"field": map[string]string{"IMService": "WeChat", "userName": "wx_demo"},
							},
						},
						"photo": map[string]interface{}{
							"signature": "SIG_ABC",
							"url":       server.URL + "/contacts/123/ck/card/avatar",
							"crop":      map[string]int{"x": 0, "y": 0, "width": 320, "height": 320},
						},
					},
				},
			}
			_ = json.NewEncoder(w).Encode(resp)
		case "/contacts/123/ck/card/avatar":
			if !strings.Contains(r.Header.Get("Cookie"), "X-APPLE-WEBAUTH-TOKEN") {
				http.Error(w, "missing cookie", 421)
				return
			}
			w.Header().Set("Content-Type", "image/jpeg")
			_, _ = w.Write(fakeJpeg)
		default:
			http.NotFound(w, r)
		}
	}))
	defer server.Close()

	s := newContactsTestSession(t, server.URL)
	res := s.fetchContactsStartupInternal("zh_CN", "last,first")
	if !res.Success {
		t.Fatalf("expected startup success, got %+v", res.ResultBase)
	}
	if res.SyncToken != "SYNC_TOK_1" || res.PrefToken != "PREF_TOK_1" {
		t.Fatalf("unexpected tokens: %s / %s", res.SyncToken, res.PrefToken)
	}
	if len(res.Contacts) != 1 || len(res.Groups) != 1 {
		t.Fatalf("expected 1 contact & 1 group, got %d / %d", len(res.Contacts), len(res.Groups))
	}
	c := res.Contacts[0]
	if c.Phones[0].Label != "中国移动" || c.StreetAddresses[0].Field.SubLocality != "市北区" || c.IMs[0].Field.UserName != "wx_demo" {
		t.Fatalf("unexpected parsed contact fields: %+v", c)
	}
	if !strings.Contains(c.RawCardJSON, `"whitelisted":true`) {
		t.Fatalf("expected RawCardJSON to retain unknown fields, got: %s", c.RawCardJSON)
	}

	photoRes := s.fetchContactPhotoBase64Internal(c.Photo.URL)
	if !photoRes.Success || photoRes.ByteCount != len(fakeJpeg) {
		t.Fatalf("expected photo download success, got %+v", photoRes)
	}
	decoded, err := base64.StdEncoding.DecodeString(photoRes.ImageBase64)
	if err != nil || string(decoded) != string(fakeJpeg) {
		t.Fatalf("photo bytes mismatch")
	}
}

func TestContactsChangesetIdleAnd420Fallback(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodPost || r.URL.Path != "/co/changeset" {
			http.Error(w, "bad method/path", http.StatusMethodNotAllowed)
			return
		}
		if r.URL.Query().Get("order") != "last,first" || r.URL.Query().Get("locale") == "" {
			http.Error(w, "missing order/locale", http.StatusBadRequest)
			return
		}
		tok := r.URL.Query().Get("syncToken")
		if tok == "CURRENT" {
			w.Header().Set("Content-Type", "application/json")
			_, _ = w.Write([]byte("{}"))
			return
		}
		w.WriteHeader(420)
		_, _ = w.Write([]byte(`{"errorReason":"Invalid sync token","errorCode":420}`))
	}))
	defer server.Close()

	s := newContactsTestSession(t, server.URL)

	idle := s.checkContactsChangesetInternal("CURRENT", "PREF", "zh_CN", "last,first")
	if !idle.Success || idle.HasChanges || idle.NeedFullSync {
		t.Fatalf("expected clean idle changeset, got %+v", idle)
	}

	stale := s.checkContactsChangesetInternal("STALE", "PREF", "zh_CN", "last,first")
	if !stale.Success || !stale.HasChanges || !stale.NeedFullSync {
		t.Fatalf("expected 420 to trigger needFullSync, got %+v", stale)
	}
}

func TestContactsUpsertPreservesUnknownFieldsAndPhoto(t *testing.T) {
	var lastPutCard map[string]interface{}
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path == "/co/contacts/card" && r.Method == http.MethodPost && r.URL.Query().Get("method") == "PUT" {
			body, _ := io.ReadAll(r.Body)
			var payload struct {
				Contacts []map[string]interface{} `json:"contacts"`
			}
			_ = json.Unmarshal(body, &payload)
			lastPutCard = payload.Contacts[0]
			lastPutCard["etag"] = "E2"
			_ = json.NewEncoder(w).Encode(map[string]interface{}{
				"syncToken": "SYNC_2",
				"prefToken": "PREF_2",
				"contacts":  []interface{}{lastPutCard},
			})
			return
		}
		http.Error(w, "unexpected request", http.StatusBadRequest)
	}))
	defer server.Close()

	s := newContactsTestSession(t, server.URL)
	baseRaw := `{"contactId":"C-1","etag":"E1","firstName":"Old","lastName":"Name","whitelisted":true,"profiles":[{"field":"twitter","user":"demo"}],"photo":{"signature":"SIG1","url":"https://gateway.icloud.com.cn/contacts/1/ck/card/x","crop":{"x":0,"y":0,"width":200,"height":200}}}`
	editedDTO := ContactDTO{
		ContactID: "C-1",
		Etag:      "E1",
		FirstName: "NewFirst",
		LastName:  "Name",
		Notes:     "Edited on Android",
		Phones:    []ContactLabeledValueDTO{{Label: "MOBILE", Field: "+8613900000000"}},
	}
	dtoBytes, _ := json.Marshal(editedDTO)
	res := s.upsertContactInternal(string(dtoBytes), baseRaw, "SYNC_1", "PREF_1", "zh_CN", "last,first")
	if !res.Success {
		t.Fatalf("expected PUT success, got %+v", res.ResultBase)
	}
	if res.Contact == nil || res.Contact.Etag != "E2" || res.SyncToken != "SYNC_2" {
		t.Fatalf("unexpected upsert result: %+v", res)
	}
	if lastPutCard["photo"] == nil {
		t.Fatalf("expected original photo object to be preserved on PUT")
	}
	if lastPutCard["profiles"] == nil || lastPutCard["whitelisted"] != true {
		t.Fatalf("expected original Apple-specific fields (profiles, whitelisted) to be preserved on PUT: %+v", lastPutCard)
	}
	if lastPutCard["firstName"] != "NewFirst" || lastPutCard["notes"] != "Edited on Android" {
		t.Fatalf("expected edited fields applied: %+v", lastPutCard)
	}
}

func TestContactsUpsertMergesSocialProfilesAndPreservesAppleInternal(t *testing.T) {
	baseRaw := `{"contactId":"C-2","etag":"E1","firstName":"Mo","profiles":[{"field":"x-apple:RYQ59","user":"RYQ59"},{"field":"http://twitter.com/old","label":"TWITTER","user":"old"}]}`
	var m map[string]interface{}
	if err := json.Unmarshal([]byte(baseRaw), &m); err != nil {
		t.Fatal(err)
	}
	dto := ContactDTO{
		ContactID:       "C-2",
		Etag:            "E1",
		FirstName:       "Mo",
		ProfilesManaged: true,
		Profiles: []ContactProfileDTO{
			{Label: "TWITTER", Field: "https://twitter.com/meow_huan", User: "meow_huan"},
		},
	}
	mergeContactDTOIntoCardMap(m, dto, true)
	profiles, ok := m["profiles"].([]interface{})
	if !ok || len(profiles) != 2 {
		t.Fatalf("expected 2 merged profiles (1 x-apple + 1 twitter), got %#v", m["profiles"])
	}
	first := profiles[0].(map[string]interface{})
	second := profiles[1].(map[string]interface{})
	if first["field"] != "x-apple:RYQ59" {
		t.Fatalf("expected x-apple internal profile preserved first, got %#v", first)
	}
	if second["label"] != "TWITTER" || second["field"] != "https://twitter.com/meow_huan" || second["user"] != "meow_huan" {
		t.Fatalf("expected updated twitter profile, got %#v", second)
	}

	// Deleting visible social profile on Android must still retain x-apple internal entries.
	dto.Profiles = nil
	mergeContactDTOIntoCardMap(m, dto, true)
	profilesAfterDelete, ok := m["profiles"].([]interface{})
	if !ok || len(profilesAfterDelete) != 1 {
		t.Fatalf("expected 1 remaining x-apple profile after delete, got %#v", m["profiles"])
	}
}

func TestContactsUpsertPhotoUploadAndRemove(t *testing.T) {
	m := map[string]interface{}{"contactId": "C-P", "etag": "E1"}
	dto := ContactDTO{
		ContactID:    "C-P",
		Etag:         "E1",
		FirstName:    "神入",
		PhotoDataURL: "data:image/jpeg;base64,/9j/4AAQ",
		Photo: &ContactPhotoDTO{
			Crop: &ContactPhotoCropDTO{X: 0, Y: 0, Width: 320, Height: 320},
		},
	}
	mergeContactDTOIntoCardMap(m, dto, true)
	photoMap, ok := m["photo"].(map[string]interface{})
	if !ok || photoMap["url"] != "data:image/jpeg;base64,/9j/4AAQ" {
		t.Fatalf("expected inline data URL in photo object, got %#v", m["photo"])
	}
	cropMap, ok := photoMap["crop"].(map[string]int)
	if !ok || cropMap["width"] != 320 || cropMap["height"] != 320 {
		t.Fatalf("expected crop dimensions preserved, got %#v", photoMap["crop"])
	}

	// Removing photo clears m["photo"].
	dto.PhotoDataURL = ""
	dto.PhotoRemove = true
	mergeContactDTOIntoCardMap(m, dto, true)
	if _, exists := m["photo"]; exists {
		t.Fatalf("expected photo deleted when PhotoRemove=true, got %#v", m["photo"])
	}
}

func TestContactsDeleteAndGroupCRUD(t *testing.T) {
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/co/contacts/card":
			if r.URL.Query().Get("method") == "DELETE" {
				_ = json.NewEncoder(w).Encode(map[string]interface{}{
					"syncToken": "SYNC_DEL",
					"prefToken": "PREF_DEL",
					"deletes":   map[string]interface{}{"contactIds": []string{"C-1"}},
				})
				return
			}
		case "/co/groups/card":
			switch r.URL.Query().Get("method") {
			case "":
				_ = json.NewEncoder(w).Encode(map[string]interface{}{
					"syncToken": "SYNC_G1",
					"prefToken": "PREF_G1",
					"groups":    []interface{}{map[string]interface{}{"groupId": "G-1", "name": "工作", "etag": "GE1", "contactIds": []string{"C-1"}}},
				})
				return
			case "DELETE":
				_ = json.NewEncoder(w).Encode(map[string]interface{}{
					"syncToken": "SYNC_G2",
					"prefToken": "PREF_G2",
					"deletes":   map[string]interface{}{"groupIds": []string{"G-1"}},
				})
				return
			}
		}
		http.Error(w, "unexpected", http.StatusBadRequest)
	}))
	defer server.Close()

	s := newContactsTestSession(t, server.URL)

	delRes := s.deleteContactsInternal(`[{"contactId":"C-1","etag":"E1"}]`, "SYNC_1", "PREF_1", "zh_CN", "last,first")
	if !delRes.Success || len(delRes.DeletedContactIDs) != 1 || delRes.SyncToken != "SYNC_DEL" {
		t.Fatalf("delete contacts failed: %+v", delRes)
	}

	grpRes := s.upsertContactGroupInternal(`{"groupId":"G-1","name":"工作","contactIds":["C-1"]}`, "SYNC_1", "PREF_1", "zh_CN", "last,first")
	if !grpRes.Success || grpRes.Group == nil || grpRes.Group.Etag != "GE1" {
		t.Fatalf("create group failed: %+v", grpRes)
	}

	grpDel := s.deleteContactGroupInternal("G-1", "GE1", "SYNC_G1", "PREF_G1", "zh_CN", "last,first")
	if !grpDel.Success || len(grpDel.DeletedGroupIDs) != 1 || grpDel.SyncToken != "SYNC_G2" {
		t.Fatalf("delete group failed: %+v", grpDel)
	}
}
