package icloudcore

import (
	"encoding/json"
	"io"
	"strings"
	"sync"
	"time"
)

// PhotoUploadProgress mirrors DriveUploadProgress for photo/video backup progress polling.
type PhotoUploadProgress struct {
	BytesUploaded int64   `json:"bytesUploaded"`
	TotalBytes    int64   `json:"totalBytes"`
	Progress      float64 `json:"progress"`
	Phase         string  `json:"phase"`
}

var (
	photoProgressMutex     sync.RWMutex
	photoProgressMap       = make(map[string]PhotoUploadProgress)
	photoProgressUpdatedAt = make(map[string]time.Time)
)

func sweepStalePhotoProgressLocked(now time.Time) {
	for k, at := range photoProgressUpdatedAt {
		if now.Sub(at) > progressEntryTTL {
			delete(photoProgressUpdatedAt, k)
			delete(photoProgressMap, k)
		}
	}
}

func updatePhotoUploadProgress(key string, read, total int64, phase string) {
	key = strings.TrimSpace(key)
	if key == "" {
		return
	}
	if read < 0 {
		read = 0
	}
	if total > 0 && read > total {
		read = total
	}
	var pct float64
	if total > 0 {
		pct = (float64(read) / float64(total)) * 100.0
		if pct > 100.0 {
			pct = 100.0
		}
	} else if phase == PhaseCommit {
		pct = 100.0
	}
	now := time.Now()
	photoProgressMutex.Lock()
	sweepStalePhotoProgressLocked(now)
	photoProgressMap[key] = PhotoUploadProgress{
		BytesUploaded: read,
		TotalBytes:    total,
		Progress:      pct,
		Phase:         phase,
	}
	photoProgressUpdatedAt[key] = now
	photoProgressMutex.Unlock()
}

// GetPhotoUploadProgress returns current photo upload progress JSON for a key, or "" if absent/stale.
func GetPhotoUploadProgress(key string) string {
	key = strings.TrimSpace(key)
	if key == "" {
		return ""
	}
	now := time.Now()
	photoProgressMutex.RLock()
	prog, ok := photoProgressMap[key]
	stale := ok && now.Sub(photoProgressUpdatedAt[key]) > progressEntryTTL
	photoProgressMutex.RUnlock()
	if !ok || stale {
		return ""
	}
	b, _ := json.Marshal(prog)
	return string(b)
}

// ClearPhotoUploadProgress removes any tracked photo upload progress entry for key.
func ClearPhotoUploadProgress(key string) {
	key = strings.TrimSpace(key)
	if key == "" {
		return
	}
	photoProgressMutex.Lock()
	delete(photoProgressMap, key)
	delete(photoProgressUpdatedAt, key)
	photoProgressMutex.Unlock()
}

// photoCallbackReader reports cumulative read bytes without implementing io.Closer so net/http does
// not close an *os.File before callers expect it to.
type photoCallbackReader struct {
	reader     io.Reader
	total      int64
	read       int64
	lastUpdate time.Time
	onBytes    func(read, total int64)
}

func (pr *photoCallbackReader) Read(p []byte) (int, error) {
	n, err := pr.reader.Read(p)
	if n > 0 {
		pr.read += int64(n)
		now := time.Now()
		if pr.onBytes != nil && (now.Sub(pr.lastUpdate) >= 150*time.Millisecond || (pr.total > 0 && pr.read >= pr.total) || err != nil) {
			pr.lastUpdate = now
			pr.onBytes(pr.read, pr.total)
		}
	}
	return n, err
}
