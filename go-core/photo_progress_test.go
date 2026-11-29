package icloudcore

import (
	"encoding/json"
	"testing"
)

func TestPhotoUploadProgressLifecycle(t *testing.T) {
	key := "photo_test_42"
	ClearPhotoUploadProgress(key)

	if got := GetPhotoUploadProgress(key); got != "" {
		t.Fatalf("expected empty progress initially, got %q", got)
	}

	updatePhotoUploadProgress(key, 500, 1000, PhaseHash)
	var p PhotoUploadProgress
	if err := json.Unmarshal([]byte(GetPhotoUploadProgress(key)), &p); err != nil {
		t.Fatalf("unmarshal hash progress: %v", err)
	}
	if p.Phase != PhaseHash || p.BytesUploaded != 500 || p.TotalBytes != 1000 || p.Progress != 50 {
		t.Fatalf("unexpected hash progress: %+v", p)
	}

	// Over-reported read bytes must clamp to 100%.
	updatePhotoUploadProgress(key, 1200, 1000, PhaseUpload)
	if err := json.Unmarshal([]byte(GetPhotoUploadProgress(key)), &p); err != nil {
		t.Fatalf("unmarshal upload progress: %v", err)
	}
	if p.Phase != PhaseUpload || p.BytesUploaded != 1000 || p.Progress != 100 {
		t.Fatalf("unexpected clamped upload progress: %+v", p)
	}

	updatePhotoUploadProgress(key, 1000, 1000, PhaseCommit)
	if err := json.Unmarshal([]byte(GetPhotoUploadProgress(key)), &p); err != nil {
		t.Fatalf("unmarshal commit progress: %v", err)
	}
	if p.Phase != PhaseCommit {
		t.Fatalf("expected COMMIT phase, got %q", p.Phase)
	}

	ClearPhotoUploadProgress(key)
	if got := GetPhotoUploadProgress(key); got != "" {
		t.Fatalf("expected cleared progress, got %q", got)
	}
}
