package icloudcore

import (
	"encoding/base64"
	"encoding/json"
	"strings"

	"howett.net/plist"
)

type PhotoPersonItem struct {
	ID              string `json:"id"`
	DisplayName     string `json:"displayName"`
	FullName        string `json:"fullName"`
	VerifiedType    int64  `json:"verifiedType"` // 1 = verified named, 2 = unverified cluster, -2 = merged alias
	DetectionType   int64  `json:"detectionType"`
	ManualSortOrder int64  `json:"manualSortOrder"`
	MergeTargetID   string `json:"mergeTargetId,omitempty"`
	RecordChangeTag string `json:"recordChangeTag,omitempty"`
}

type PhotoFaceCropItem struct {
	ID              string `json:"id"`
	PersonID        string `json:"personId"`
	CropType        int64  `json:"cropType"`
	ThumbURL        string `json:"thumbUrl,omitempty"`
	FileSize        int64  `json:"fileSize"`
	RecordChangeTag string `json:"recordChangeTag,omitempty"`
}

type PhotoAssetFaceLink struct {
	AssetID   string   `json:"assetId"`
	PersonIDs []string `json:"personIds"`
}

type PhotoMemoryAssetRef struct {
	AssetID          string `json:"assetId"`
	MasterID         string `json:"masterId,omitempty"`
	Position         int    `json:"position"`
	IsRepresentative bool   `json:"isRepresentative,omitempty"`
	IsCurated        bool   `json:"isCurated,omitempty"`
	IsKeyAsset       bool   `json:"isKeyAsset,omitempty"`
}

type PhotoMemoryItem struct {
	ID                 string                `json:"id"`
	Title              string                `json:"title"`
	Subtitle           string                `json:"subtitle"`
	CreateDate         int64                 `json:"createDate"`
	KeyAssetID         string                `json:"keyAssetId,omitempty"`
	StoryTitleCategory string                `json:"storyTitleCategory,omitempty"`
	StoryColorCategory string                `json:"storyColorCategory,omitempty"`
	MemoryType         int64                 `json:"memoryType"`
	Subtype            int64                 `json:"subtype"`
	Score              float64               `json:"score"`
	IsFavorite         bool                  `json:"isFavorite"`
	IsRejected         bool                  `json:"isRejected"`
	IsUserCreated      bool                  `json:"isUserCreated"`
	RemappedID         string                `json:"remappedId,omitempty"`
	Assets             []PhotoMemoryAssetRef `json:"assets"`
	RecordChangeTag    string                `json:"recordChangeTag,omitempty"`
}

type CollectionsChangesResult struct {
	ResultBase
	Albums              []PhotoAlbumItem         `json:"albums"`
	DeletedAlbumIDs     []string                 `json:"deletedAlbumIds"`
	Relations           []PhotoAlbumRelationItem `json:"relations"`
	DeletedRelationIDs  []string                 `json:"deletedRelationIds"`
	Persons             []PhotoPersonItem        `json:"persons"`
	DeletedPersonIDs    []string                 `json:"deletedPersonIds"`
	FaceCrops           []PhotoFaceCropItem      `json:"faceCrops"`
	DeletedFaceCropIDs  []string                 `json:"deletedFaceCropIds"`
	Memories            []PhotoMemoryItem        `json:"memories"`
	DeletedMemoryIDs    []string                 `json:"deletedMemoryIds"`
	AssetFaceLinks      []PhotoAssetFaceLink     `json:"assetFaceLinks"`
	ClearedAssetFaceIDs []string                 `json:"clearedAssetFaceIds"`
	SyncToken           string                   `json:"syncToken,omitempty"`
	MoreComing          bool                     `json:"moreComing"`
}

type FaceCropRefreshResult struct {
	ResultBase
	FaceCrops []PhotoFaceCropItem `json:"faceCrops"`
}

var collectionsDesiredKeys = []string{
	"recordName", "recordType", "recordChangeTag",
	// CPLAlbum
	"albumNameEnc", "albumType", "parentId", "position", "sortType", "sortAscending", "importedByBundleIdentifierEnc",
	// CPLContainerRelation
	"containerId", "itemId", "isKeyAsset",
	// CPLPerson
	"displayName", "personFullNameEnc", "verifiedType", "detectionTypeEnc", "manualSortOrder", "mergeTargetRef",
	// CPLFaceCrop
	"personRef", "type", "resFaceCropRes", "resFaceCropFileSize",
	// CPLMemory
	"title", "subtitle", "createDate", "assetList", "graphData", "isFavorite", "isRejected", "isUserCreated", "subtype", "score", "remappedRef",
	// CPLAsset face linkage + delete marker
	"faces", "isDeleted",
}

// FetchCollectionsChangesPage fetches one records/changes page covering Albums, Relations, Persons, FaceCrops, Memories, and Asset.faces.
func FetchCollectionsChangesPage(syncToken string, limit int) string {
	s := GetSession()
	if s == nil {
		return marshalCollectionsError(failBase(ErrCodeAuthExpired, 0, "No active session"))
	}
	if limit <= 0 {
		limit = 200
	}
	if limit > 200 {
		limit = 200
	}

	payload := map[string]interface{}{
		"zoneID":       map[string]string{"zoneName": "PrimarySync"},
		"resultsLimit": limit,
		"desiredKeys":  collectionsDesiredKeys,
	}
	if strings.TrimSpace(syncToken) != "" {
		payload["syncToken"] = syncToken
	}

	status, body, base := ckPostRaw(s, "records/changes", payload)
	if !base.Success {
		return marshalCollectionsError(base)
	}

	var parsed struct {
		Records    []CKRecord `json:"records"`
		SyncToken  string     `json:"syncToken"`
		MoreComing bool       `json:"moreComing"`
	}
	if err := json.Unmarshal(body, &parsed); err != nil {
		return marshalCollectionsError(failBase(ErrCodeParse, status, err.Error()))
	}

	res := CollectionsChangesResult{
		ResultBase:          okBase(),
		Albums:              []PhotoAlbumItem{},
		DeletedAlbumIDs:     []string{},
		Relations:           []PhotoAlbumRelationItem{},
		DeletedRelationIDs:  []string{},
		Persons:             []PhotoPersonItem{},
		DeletedPersonIDs:    []string{},
		FaceCrops:           []PhotoFaceCropItem{},
		DeletedFaceCropIDs:  []string{},
		Memories:            []PhotoMemoryItem{},
		DeletedMemoryIDs:    []string{},
		AssetFaceLinks:      []PhotoAssetFaceLink{},
		ClearedAssetFaceIDs: []string{},
		SyncToken:           parsed.SyncToken,
		MoreComing:          parsed.MoreComing,
	}

	for _, rec := range parsed.Records {
		switch rec.RecordType {
		case "CPLAlbum":
			if rec.Deleted || rec.Fields["isDeleted"].AsInt64() == 1 {
				res.DeletedAlbumIDs = append(res.DeletedAlbumIDs, rec.RecordName)
			} else if item, ok := parseAlbumRecord(rec); ok {
				res.Albums = append(res.Albums, item)
			}
		case "CPLContainerRelation":
			if rec.Deleted || rec.Fields["isDeleted"].AsInt64() == 1 {
				res.DeletedRelationIDs = append(res.DeletedRelationIDs, rec.RecordName)
			} else if rel, ok := parseRelationRecord(rec); ok {
				res.Relations = append(res.Relations, rel)
			}
		case "CPLPerson":
			if rec.Deleted {
				res.DeletedPersonIDs = append(res.DeletedPersonIDs, rec.RecordName)
			} else if person, ok := parsePersonRecord(rec); ok {
				res.Persons = append(res.Persons, person)
			}
		case "CPLFaceCrop":
			if rec.Deleted {
				res.DeletedFaceCropIDs = append(res.DeletedFaceCropIDs, rec.RecordName)
			} else if crop, ok := parseFaceCropRecord(rec); ok {
				res.FaceCrops = append(res.FaceCrops, crop)
			}
		case "CPLMemory":
			if rec.Deleted {
				res.DeletedMemoryIDs = append(res.DeletedMemoryIDs, rec.RecordName)
			} else if mem, ok := parseMemoryRecord(rec); ok {
				res.Memories = append(res.Memories, mem)
			}
		case "CPLAsset":
			if rec.Deleted || rec.Fields["isDeleted"].AsInt64() == 1 {
				res.ClearedAssetFaceIDs = append(res.ClearedAssetFaceIDs, rec.RecordName)
				continue
			}
			facesField, hasFaces := rec.Fields["faces"]
			if !hasFaces {
				continue
			}
			uuids := decodeAssetFacesPersonUUIDs(facesField.AsString())
			if len(uuids) > 0 {
				res.AssetFaceLinks = append(res.AssetFaceLinks, PhotoAssetFaceLink{
					AssetID:   rec.RecordName,
					PersonIDs: uuids,
				})
			} else {
				res.ClearedAssetFaceIDs = append(res.ClearedAssetFaceIDs, rec.RecordName)
			}
		}
	}

	return marshalJSONString(res)
}

// RefreshFaceCropUrls refreshes 12-minute signed CDN URLs for CPLFaceCrop records.
func RefreshFaceCropUrls(faceCropIDsJSON string) string {
	s := GetSession()
	if s == nil {
		return marshalJSONString(FaceCropRefreshResult{ResultBase: failBase(ErrCodeAuthExpired, 0, "No active session"), FaceCrops: []PhotoFaceCropItem{}})
	}
	ids, err := parseStringArrayJSON(faceCropIDsJSON)
	if err != nil || len(ids) == 0 {
		return marshalJSONString(FaceCropRefreshResult{ResultBase: okBase(), FaceCrops: []PhotoFaceCropItem{}})
	}

	recs, base := ckLookupRecords(s, ids, []string{
		"recordName", "recordType", "recordChangeTag",
		"personRef", "type", "resFaceCropRes", "resFaceCropFileSize",
	})
	if !base.Success {
		return marshalJSONString(FaceCropRefreshResult{ResultBase: base, FaceCrops: []PhotoFaceCropItem{}})
	}

	crops := make([]PhotoFaceCropItem, 0, len(recs))
	for _, rec := range recs {
		if rec.Deleted {
			continue
		}
		if crop, ok := parseFaceCropRecord(rec); ok {
			crops = append(crops, crop)
		}
	}
	return marshalJSONString(FaceCropRefreshResult{ResultBase: okBase(), FaceCrops: crops})
}

func parsePersonRecord(rec CKRecord) (PhotoPersonItem, bool) {
	if rec.RecordName == "" {
		return PhotoPersonItem{}, false
	}
	display := decodeFilename(rec.Fields["displayName"].AsString(), "")
	full := decodeFilename(rec.Fields["personFullNameEnc"].AsString(), "")
	if display == "" {
		display = full
	}
	if full == "" {
		full = display
	}
	return PhotoPersonItem{
		ID:              rec.RecordName,
		DisplayName:     display,
		FullName:        full,
		VerifiedType:    rec.Fields["verifiedType"].AsInt64(),
		DetectionType:   decodePlistInt64(rec.Fields["detectionTypeEnc"].AsString()),
		ManualSortOrder: rec.Fields["manualSortOrder"].AsInt64(),
		MergeTargetID:   rec.Fields["mergeTargetRef"].AsMasterRef(),
		RecordChangeTag: rec.RecordChangeTag,
	}, true
}

func parseFaceCropRecord(rec CKRecord) (PhotoFaceCropItem, bool) {
	if rec.RecordName == "" {
		return PhotoFaceCropItem{}, false
	}
	personID := rec.Fields["personRef"].AsMasterRef()
	if personID == "" {
		return PhotoFaceCropItem{}, false
	}
	resObj := rec.Fields["resFaceCropRes"].AsResource()
	return PhotoFaceCropItem{
		ID:              rec.RecordName,
		PersonID:        personID,
		CropType:        rec.Fields["type"].AsInt64(),
		ThumbURL:        resObj.DownloadURL,
		FileSize:        rec.Fields["resFaceCropFileSize"].AsInt64(),
		RecordChangeTag: rec.RecordChangeTag,
	}, true
}

func parseMemoryRecord(rec CKRecord) (PhotoMemoryItem, bool) {
	if rec.RecordName == "" {
		return PhotoMemoryItem{}, false
	}
	assets := decodeMemoryAssetList(rec.Fields["assetList"].AsString())
	keyAssetID, titleCat, colorCat := decodeMemoryGraphData(rec.Fields["graphData"].AsString())
	if keyAssetID == "" {
		for _, a := range assets {
			if a.IsKeyAsset {
				keyAssetID = a.AssetID
				break
			}
		}
		if keyAssetID == "" && len(assets) > 0 {
			keyAssetID = assets[0].AssetID
		}
	}

	var score float64
	if len(rec.Fields["score"].Value) > 0 {
		_ = json.Unmarshal(rec.Fields["score"].Value, &score)
	}

	return PhotoMemoryItem{
		ID:                 rec.RecordName,
		Title:              decodeFilename(rec.Fields["title"].AsString(), ""),
		Subtitle:           decodeFilename(rec.Fields["subtitle"].AsString(), ""),
		CreateDate:         rec.Fields["createDate"].AsInt64(),
		KeyAssetID:         keyAssetID,
		StoryTitleCategory: titleCat,
		StoryColorCategory: colorCat,
		MemoryType:         rec.Fields["type"].AsInt64(),
		Subtype:            rec.Fields["subtype"].AsInt64(),
		Score:              score,
		IsFavorite:         rec.Fields["isFavorite"].AsBool(),
		IsRejected:         rec.Fields["isRejected"].AsBool(),
		IsUserCreated:      rec.Fields["isUserCreated"].AsBool(),
		RemappedID:         rec.Fields["remappedRef"].AsMasterRef(),
		Assets:             assets,
		RecordChangeTag:    rec.RecordChangeTag,
	}, true
}

func decodePlistInt64(b64 string) int64 {
	if b64 == "" {
		return 0
	}
	raw, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(raw) == 0 {
		return 0
	}
	var val interface{}
	if _, err := plist.Unmarshal(raw, &val); err != nil {
		return 0
	}
	switch v := val.(type) {
	case int64:
		return v
	case uint64:
		return int64(v)
	case int:
		return int64(v)
	case float64:
		return int64(v)
	default:
		return 0
	}
}

// decodeAssetFacesPersonUUIDs extracts deduplicated person UUID strings from CPLAsset.faces protobuf.
func decodeAssetFacesPersonUUIDs(b64 string) []string {
	if b64 == "" {
		return nil
	}
	raw, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(raw) == 0 {
		return nil
	}

	var out []string
	seen := make(map[string]bool)
	i := 0
	for i < len(raw) {
		tag, n := readPBVarint(raw[i:])
		if n == 0 {
			break
		}
		i += n
		wt := tag & 7
		fn := tag >> 3
		switch wt {
		case 0:
			_, vn := readPBVarint(raw[i:])
			if vn == 0 {
				return out
			}
			i += vn
		case 1:
			if i+8 > len(raw) {
				return out
			}
			i += 8
		case 5:
			if i+4 > len(raw) {
				return out
			}
			i += 4
		case 2:
			ln, lnN := readPBVarint(raw[i:])
			if lnN == 0 || int(ln) < 0 || i+lnN+int(ln) > len(raw) {
				return out
			}
			sub := raw[i+lnN : i+lnN+int(ln)]
			i += lnN + int(ln)
			if fn == 2 {
				if uuid := extractPBField1String(sub); uuid != "" && !seen[uuid] {
					seen[uuid] = true
					out = append(out, uuid)
				}
			}
		default:
			return out
		}
	}
	return out
}

func extractPBField1String(msg []byte) string {
	i := 0
	for i < len(msg) {
		tag, n := readPBVarint(msg[i:])
		if n == 0 {
			return ""
		}
		i += n
		wt := tag & 7
		fn := tag >> 3
		switch wt {
		case 0:
			_, vn := readPBVarint(msg[i:])
			if vn == 0 {
				return ""
			}
			i += vn
		case 1:
			if i+8 > len(msg) {
				return ""
			}
			i += 8
		case 5:
			if i+4 > len(msg) {
				return ""
			}
			i += 4
		case 2:
			ln, lnN := readPBVarint(msg[i:])
			if lnN == 0 || int(ln) < 0 || i+lnN+int(ln) > len(msg) {
				return ""
			}
			if fn == 1 {
				return string(msg[i+lnN : i+lnN+int(ln)])
			}
			i += lnN + int(ln)
		default:
			return ""
		}
	}
	return ""
}

// decodeMemoryAssetList parses CPLMemory.assetList protobuf (repeated field 1 entry with assetId, flags, masterId).
func decodeMemoryAssetList(b64 string) []PhotoMemoryAssetRef {
	if b64 == "" {
		return []PhotoMemoryAssetRef{}
	}
	raw, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(raw) == 0 {
		return []PhotoMemoryAssetRef{}
	}

	out := make([]PhotoMemoryAssetRef, 0)
	i := 0
	for i < len(raw) {
		tag, n := readPBVarint(raw[i:])
		if n == 0 {
			break
		}
		i += n
		wt := tag & 7
		fn := tag >> 3
		switch wt {
		case 0:
			_, vn := readPBVarint(raw[i:])
			if vn == 0 {
				return out
			}
			i += vn
		case 1:
			if i+8 > len(raw) {
				return out
			}
			i += 8
		case 5:
			if i+4 > len(raw) {
				return out
			}
			i += 4
		case 2:
			ln, lnN := readPBVarint(raw[i:])
			if lnN == 0 || int(ln) < 0 || i+lnN+int(ln) > len(raw) {
				return out
			}
			sub := raw[i+lnN : i+lnN+int(ln)]
			i += lnN + int(ln)
			if fn == 1 {
				if ref, ok := parseMemoryAssetEntry(sub, len(out)); ok {
					out = append(out, ref)
				}
			}
		default:
			return out
		}
	}
	return out
}

func parseMemoryAssetEntry(msg []byte, pos int) (PhotoMemoryAssetRef, bool) {
	ref := PhotoMemoryAssetRef{Position: pos}
	i := 0
	for i < len(msg) {
		tag, n := readPBVarint(msg[i:])
		if n == 0 {
			break
		}
		i += n
		wt := tag & 7
		fn := tag >> 3
		switch wt {
		case 0:
			_, vn := readPBVarint(msg[i:])
			if vn == 0 {
				return ref, ref.AssetID != ""
			}
			i += vn
		case 1:
			if i+8 > len(msg) {
				return ref, ref.AssetID != ""
			}
			i += 8
		case 5:
			if i+4 > len(msg) {
				return ref, ref.AssetID != ""
			}
			i += 4
		case 2:
			ln, lnN := readPBVarint(msg[i:])
			if lnN == 0 || int(ln) < 0 || i+lnN+int(ln) > len(msg) {
				return ref, ref.AssetID != ""
			}
			val := msg[i+lnN : i+lnN+int(ln)]
			i += lnN + int(ln)
			switch fn {
			case 1:
				ref.AssetID = string(val)
			case 4:
				ref.MasterID = string(val)
			case 2:
				parseMemoryAssetFlags(val, &ref)
			}
		default:
			return ref, ref.AssetID != ""
		}
	}
	return ref, ref.AssetID != ""
}

func parseMemoryAssetFlags(msg []byte, ref *PhotoMemoryAssetRef) {
	i := 0
	for i < len(msg) {
		tag, n := readPBVarint(msg[i:])
		if n == 0 {
			return
		}
		i += n
		wt := tag & 7
		fn := tag >> 3
		if wt != 0 {
			return
		}
		v, vn := readPBVarint(msg[i:])
		if vn == 0 {
			return
		}
		i += vn
		switch fn {
		case 1:
			ref.IsRepresentative = v != 0
		case 2:
			ref.IsCurated = v != 0
		case 3:
			ref.IsKeyAsset = v != 0
		}
	}
}

func decodeMemoryGraphData(b64 string) (keyAssetID, titleCategory, colorCategory string) {
	if b64 == "" {
		return "", "", ""
	}
	raw, err := base64.StdEncoding.DecodeString(b64)
	if err != nil || len(raw) == 0 {
		return "", "", ""
	}
	var archive struct {
		Top struct {
			Root plist.UID `plist:"root"`
		} `plist:"$top"`
		Objects []interface{} `plist:"$objects"`
	}
	if _, err := plist.Unmarshal(raw, &archive); err != nil || len(archive.Objects) == 0 {
		return "", "", ""
	}

	rootDict := resolveArchiveDict(archive.Objects, archive.Top.Root)
	if rootDict == nil {
		return "", "", ""
	}
	titleCategory = archiveObjectString(archive.Objects, rootDict["storyTitleCategory"])
	colorCategory = archiveObjectString(archive.Objects, rootDict["storyColorGradeCategory"])

	if infoVal, ok := rootDict["info"]; ok {
		if infoUID, ok := infoVal.(plist.UID); ok {
			if infoDict := resolveArchiveDict(archive.Objects, infoUID); infoDict != nil {
				keyAssetID = archiveObjectString(archive.Objects, infoDict["keyAssetUUID"])
			}
		}
	}
	return keyAssetID, titleCategory, colorCategory
}

func resolveArchiveDict(objects []interface{}, uid plist.UID) map[string]interface{} {
	idx := int(uid)
	if idx < 0 || idx >= len(objects) {
		return nil
	}
	m, ok := objects[idx].(map[string]interface{})
	if !ok {
		return nil
	}
	keysRaw, _ := m["NS.keys"].([]interface{})
	valsRaw, _ := m["NS.objects"].([]interface{})
	if len(keysRaw) != len(valsRaw) {
		return nil
	}
	out := make(map[string]interface{}, len(keysRaw))
	for i := range keysRaw {
		kUID, ok := keysRaw[i].(plist.UID)
		if !ok {
			continue
		}
		kStr := archiveObjectString(objects, kUID)
		if kStr != "" {
			out[kStr] = valsRaw[i]
		}
	}
	return out
}

func archiveObjectString(objects []interface{}, ref interface{}) string {
	uid, ok := ref.(plist.UID)
	if !ok {
		s, _ := ref.(string)
		return s
	}
	idx := int(uid)
	if idx < 0 || idx >= len(objects) {
		return ""
	}
	if s, ok := objects[idx].(string); ok {
		return s
	}
	if m, ok := objects[idx].(map[string]interface{}); ok {
		if nsStr, ok := m["NS.string"].(string); ok {
			return nsStr
		}
	}
	return ""
}

func readPBVarint(b []byte) (uint64, int) {
	var v uint64
	for idx := 0; idx < len(b) && idx < 10; idx++ {
		c := b[idx]
		v |= uint64(c&0x7f) << (7 * idx)
		if c&0x80 == 0 {
			return v, idx + 1
		}
	}
	return 0, 0
}

func marshalCollectionsError(base ResultBase) string {
	return marshalJSONString(CollectionsChangesResult{
		ResultBase:          base,
		Albums:              []PhotoAlbumItem{},
		DeletedAlbumIDs:     []string{},
		Relations:           []PhotoAlbumRelationItem{},
		DeletedRelationIDs:  []string{},
		Persons:             []PhotoPersonItem{},
		DeletedPersonIDs:    []string{},
		FaceCrops:           []PhotoFaceCropItem{},
		DeletedFaceCropIDs:  []string{},
		Memories:            []PhotoMemoryItem{},
		DeletedMemoryIDs:    []string{},
		AssetFaceLinks:      []PhotoAssetFaceLink{},
		ClearedAssetFaceIDs: []string{},
	})
}
