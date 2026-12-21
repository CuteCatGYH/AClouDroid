package icloudcore

import (
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"os"
	"strings"
)

type DriveIcon struct {
	URL  string `json:"url,omitempty"`
	Type string `json:"type,omitempty"`
	Size int    `json:"size,omitempty"`
}

type DriveItem struct {
	DrivewsID           string      `json:"drivewsid"`
	DocwsID             string      `json:"docwsid"`
	ParentID            string      `json:"parentId"`
	Name                string      `json:"name"`
	Type                string      `json:"type"` // FOLDER, FILE, APP_LIBRARY
	Zone                string      `json:"zone"`
	Size                int64       `json:"size,omitempty"`
	DateModified        string      `json:"dateModified,omitempty"`
	DateChanged         string      `json:"dateChanged,omitempty"`
	DateCreated         string      `json:"dateCreated,omitempty"`
	Etag                string      `json:"etag,omitempty"`
	Extension           string      `json:"extension,omitempty"`
	DirectChildrenCount int         `json:"directChildrenCount,omitempty"`
	ItemID              string      `json:"item_id,omitempty"`
	ShortGUID           string      `json:"shortGUID,omitempty"`
	Icons               []DriveIcon `json:"icons,omitempty"`
	SupportedTypes      []string    `json:"supportedTypes,omitempty"`
	SupportedExtensions []string    `json:"supportedExtensions,omitempty"`
	RestorePath         string      `json:"restorePath,omitempty"`
	DateExpiration      string      `json:"dateExpiration,omitempty"`
	Status              string      `json:"status,omitempty"`
}

type DriveFolderListResult struct {
	ResultBase
	DrivewsID string      `json:"drivewsid,omitempty"`
	Items     []DriveItem `json:"items"`
}

func marshalDriveFolderListResult(base ResultBase, drivewsID string, items []DriveItem) string {
	if items == nil {
		items = []DriveItem{}
	}
	res := DriveFolderListResult{
		ResultBase: base,
		DrivewsID:  drivewsID,
		Items:      items,
	}
	b, _ := json.Marshal(res)
	return string(b)
}

// RetrieveItemDetailsInFolders lists the contents of a Drive folder by drivewsID.
//
// Default parent ID (root): "FOLDER::com.apple.CloudDocs::root".
// Endpoint: POST {DrivewsURL}/retrieveItemDetailsInFolders
// Body: [{"drivewsid": parentDrivewsID, "partialData": false, "includeHierarchy": false}]
func RetrieveItemDetailsInFolders(parentDrivewsID string) string {
	s := GetSession()
	if s == nil {
		return marshalDriveFolderListResult(failBase(ErrCodeAuthExpired, 0, "No active session"), parentDrivewsID, nil)
	}

	s.mu.RLock()
	driveURL := s.DrivewsURL
	s.mu.RUnlock()

	if driveURL == "" {
		return marshalDriveFolderListResult(failBase(ErrCodeAuthExpired, 0, "DrivewsURL is not set"), parentDrivewsID, nil)
	}

	parentDrivewsID = strings.TrimSpace(parentDrivewsID)
	if parentDrivewsID == "" || parentDrivewsID == "root" {
		parentDrivewsID = "FOLDER::com.apple.CloudDocs::root"
	}

	endpoint := strings.TrimRight(driveURL, "/") + "/retrieveItemDetailsInFolders"
	payload := []map[string]interface{}{
		{
			"drivewsid":        parentDrivewsID,
			"partialData":      false,
			"includeHierarchy": false,
		},
	}

	reqBodyBytes, err := json.Marshal(payload)
	if err != nil {
		return marshalDriveFolderListResult(failBase(ErrCodeParse, 0, "Failed to encode request payload: "+err.Error()), parentDrivewsID, nil)
	}

	req, err := s.NewRequest(http.MethodPost, endpoint, string(reqBodyBytes))
	if err != nil {
		return marshalDriveFolderListResult(failBase(ClassifyNetErr(err), 0, err.Error()), parentDrivewsID, nil)
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return marshalDriveFolderListResult(failBase(ClassifyNetErr(err), 0, err.Error()), parentDrivewsID, nil)
	}
	defer resp.Body.Close()

	s.ExtractAndSaveCookies(resp)

	bodyBytes, err := io.ReadAll(resp.Body)
	if err != nil {
		return marshalDriveFolderListResult(failBase(ErrCodeNetwork, resp.StatusCode, "Failed to read response body: "+err.Error()), parentDrivewsID, nil)
	}

	if resp.StatusCode != http.StatusOK {
		errCode := ClassifyHTTPStatus(resp.StatusCode)
		return marshalDriveFolderListResult(failBase(errCode, resp.StatusCode, formatHTTPStatusError(resp.StatusCode, bodyBytes)), parentDrivewsID, nil)
	}

	var items []DriveItem
	trimmed := bytes.TrimSpace(bodyBytes)
	if len(trimmed) > 0 {
		if trimmed[0] == '[' {
			var nodes []struct {
				DrivewsID string      `json:"drivewsid"`
				Items     []DriveItem `json:"items"`
			}
			if err := json.Unmarshal(trimmed, &nodes); err == nil {
				for _, n := range nodes {
					items = append(items, n.Items...)
				}
			} else {
				return marshalDriveFolderListResult(failBase(ErrCodeParse, resp.StatusCode, "Failed to parse folder array: "+err.Error()), parentDrivewsID, nil)
			}
		} else {
			var node struct {
				DrivewsID string      `json:"drivewsid"`
				Items     []DriveItem `json:"items"`
			}
			if err := json.Unmarshal(trimmed, &node); err == nil {
				items = node.Items
			} else {
				return marshalDriveFolderListResult(failBase(ErrCodeParse, resp.StatusCode, "Failed to parse folder object: "+err.Error()), parentDrivewsID, nil)
			}
		}
	}

	return marshalDriveFolderListResult(okBase(), parentDrivewsID, items)
}

func marshalFetchIconResult(base ResultBase, length int, contentType string, finalURL string) string {
	res := struct {
		ResultBase
		Length      int    `json:"len"`
		ContentType string `json:"type,omitempty"`
		FinalURL    string `json:"finalUrl,omitempty"`
	}{
		ResultBase:  base,
		Length:      length,
		ContentType: contentType,
		FinalURL:    finalURL,
	}
	b, _ := json.Marshal(res)
	return string(b)
}

func doFetchDriveIconRequest(iconURL string) (*http.Response, ResultBase) {
	s := GetSession()
	drivewsURL := ""
	if s != nil {
		s.mu.RLock()
		drivewsURL = s.DrivewsURL
		s.mu.RUnlock()
	}

	if _, err := validateAppleURL(iconURL, drivewsURL); err != nil {
		return nil, failBase(ErrCodeUnknown, 0, "Refused untrusted icon URL: "+err.Error())
	}
	if s == nil {
		return nil, failBase(ErrCodeAuthExpired, 0, "No active session")
	}

	req, err := s.NewRequest(http.MethodGet, strings.TrimSpace(iconURL), "")
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}

	resp, err := s.Client.Do(req)
	if err != nil {
		return nil, failBase(ClassifyNetErr(err), 0, err.Error())
	}

	if resp.StatusCode != http.StatusOK {
		bodyBytes, _ := readBoundedBody(resp.Body, 4096)
		resp.Body.Close()
		return nil, failBase(ClassifyHTTPStatus(resp.StatusCode), resp.StatusCode, formatHTTPStatusError(resp.StatusCode, bodyBytes))
	}
	return resp, okBase()
}

// FetchDriveIcon fetches the icon at iconURL using the Go session credentials.
func FetchDriveIcon(iconURL string) string {
	resp, base := doFetchDriveIconRequest(iconURL)
	if !base.Success {
		return marshalFetchIconResult(base, 0, "", "")
	}
	defer resp.Body.Close()

	bodyBytes, err := io.ReadAll(io.LimitReader(resp.Body, maxDriveIconBytes+1))
	if err != nil {
		return marshalFetchIconResult(failBase(ErrCodeNetwork, resp.StatusCode, err.Error()), 0, "", "")
	}
	if int64(len(bodyBytes)) > maxDriveIconBytes {
		return marshalFetchIconResult(failBase(ErrCodeNetwork, resp.StatusCode, "Icon response exceeds size limit"), 0, "", "")
	}

	return marshalFetchIconResult(okBase(), len(bodyBytes), resp.Header.Get("Content-Type"), resp.Request.URL.String())
}

// FetchDriveIconToPath downloads the icon at iconURL using session credentials and writes it to targetPath.
func FetchDriveIconToPath(iconURL string, targetPath string) string {
	resp, base := doFetchDriveIconRequest(iconURL)
	if !base.Success {
		return marshalFetchIconResult(base, 0, "", "")
	}
	defer resp.Body.Close()

	out, err := os.Create(targetPath)
	if err != nil {
		return marshalFetchIconResult(failBase(ErrCodeNetwork, 0, "Failed to create target file: "+err.Error()), 0, "", "")
	}

	n, err := io.Copy(out, io.LimitReader(resp.Body, maxDriveIconBytes+1))
	out.Close()
	if err != nil || n > maxDriveIconBytes {
		os.Remove(targetPath)
		msg := "Icon response exceeds size limit"
		if err != nil {
			msg = "Failed to write icon file: " + err.Error()
		}
		return marshalFetchIconResult(failBase(ErrCodeNetwork, resp.StatusCode, msg), 0, "", "")
	}

	return marshalFetchIconResult(okBase(), int(n), resp.Header.Get("Content-Type"), targetPath)
}
