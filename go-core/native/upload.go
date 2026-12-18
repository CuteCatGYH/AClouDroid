package native

// High-level entry: upload one file's bytes into the Photos zone and return the same receipt
// shape the web `/assets/upload` path produces, so the caller's record-building code is shared.

import (
	"context"
	"encoding/base64"
	"errors"
	"fmt"
	"io"
	"strings"
	"time"

	"google.golang.org/protobuf/proto"

	"icloudcore/native/pb"
)

// Receipt mirrors go-core's mmcsReceipt (the `singleFile` object of a web upload).
type Receipt struct {
	FileChecksum      string
	ReferenceChecksum string
	WrappingKey       string
	Receipt           string
	Size              int64
}

// ErrTooLarge means even the native path hit a body-size gate (has never been observed).
var ErrTooLarge = errors.New("native upload rejected with 413")

// ErrQuotaExceeded means iCloud storage quota has been exhausted on native upload.
var ErrQuotaExceeded = errors.New("native upload rejected: iCloud storage quota exceeded")

type PhotosUploader struct {
	s  *ckSession
	bk []byte
}

// DriveUploader uploads CloudDocs files through native MMCS V1 + RFC 3394 wrapped chunk keys.
type DriveUploader struct {
	s *ckSession
}

func openZoneSession(anisetteURL string, creds *Credentials, container, bundle, zone string) (*ckSession, error) {
	if !creds.Valid() {
		return nil, errors.New("not logged in for native upload")
	}
	ani, err := FetchAnisette(anisetteURL)
	if err != nil {
		return nil, err
	}
	return openZone(ani, creds, container, bundle, zone)
}

// NewPhotosUploader fetches fresh anisette, re-derives cloudKitToken and opens the Photos zone.
func NewPhotosUploader(anisetteURL string, creds *Credentials) (*PhotosUploader, error) {
	if !creds.Valid() {
		return nil, errors.New("not logged in for native upload")
	}
	bk, err := boundaryKey(creds.BoundarySecret)
	if err != nil {
		return nil, err
	}
	s, err := openZoneSession(anisetteURL, creds, PhotosContainer, PhotosBundle, PhotosZone)
	if err != nil {
		return nil, err
	}
	return &PhotosUploader{s: s, bk: bk}, nil
}

// NewDriveUploader fetches fresh anisette, re-derives cloudKitToken and opens the CloudDocs zone.
func NewDriveUploader(anisetteURL string, creds *Credentials) (*DriveUploader, error) {
	s, err := openZoneSession(anisetteURL, creds, DriveContainer, DriveBundle, DriveZone)
	if err != nil {
		return nil, err
	}
	return &DriveUploader{s: s}, nil
}

// Prepared is one file chunked and signed, ready to upload.
type Prepared struct{ pp *preparedPut }

// FileChecksum is what the CPLMaster recordName or CloudDocs asset signature will be.
func (p *Prepared) FileChecksum() string { return b64(p.pp.totalSig) }

// FileSHA256 returns the base64-encoded SHA-256 of the source file when computed during Prepare.
func (p *Prepared) FileSHA256() string {
	if len(p.pp.sha256) == 0 {
		return ""
	}
	return base64.StdEncoding.EncodeToString(p.pp.sha256)
}

func (u *PhotosUploader) Prepare(r io.ReaderAt, size int64) (*Prepared, error) {
	return u.PrepareWithProgress(r, size, nil)
}

func (u *PhotosUploader) PrepareWithProgress(r io.ReaderAt, size int64, progress func(read, total int64)) (*Prepared, error) {
	if size <= 0 {
		return nil, errors.New("empty file")
	}
	pp, err := preparePutV2WithProgress(r, size, u.bk, progress)
	if err != nil {
		return nil, err
	}
	return &Prepared{pp: pp}, nil
}

func (u *DriveUploader) Prepare(r io.ReaderAt, size int64) (*Prepared, error) {
	return u.PrepareWithProgress(r, size, nil)
}

func (u *DriveUploader) PrepareWithProgress(r io.ReaderAt, size int64, progress func(read, total int64)) (*Prepared, error) {
	return u.PrepareWithContext(context.Background(), r, size, progress)
}

func (u *DriveUploader) PrepareWithContext(ctx context.Context, r io.ReaderAt, size int64, progress func(read, total int64)) (*Prepared, error) {
	if size <= 0 {
		return nil, errors.New("empty file")
	}
	pp, err := preparePutV1WithContext(ctx, r, size, progress)
	if err != nil {
		return nil, err
	}
	return &Prepared{pp: pp}, nil
}

// Upload sends the bytes and returns the receipt. progress may be nil.
func (u *PhotosUploader) Upload(p *Prepared, r io.ReaderAt, progress func(sent, total int64)) (*Receipt, error) {
	return uploadPrepared(context.Background(), u.s, p.pp, "iclouddroid-"+strings.ToLower(NewUUID()), "CPLMaster", "resOriginalRes", r, func(sent, total int64, _, _ int) {
		if progress != nil {
			progress(sent, total)
		}
	})
}

// Upload sends the bytes using MMCS V1 and returns a receipt shaped for CloudDocs /update/documents.
func (u *DriveUploader) Upload(p *Prepared, r io.ReaderAt, progress func(sent, total int64)) (*Receipt, error) {
	return u.UploadWithContext(context.Background(), p, r, func(sent, total int64, _, _ int) {
		if progress != nil {
			progress(sent, total)
		}
	})
}

// UploadWithChunkProgress is like Upload but also reports 1-based current bucket index and total buckets.
func (u *DriveUploader) UploadWithChunkProgress(p *Prepared, r io.ReaderAt, progress func(sent, total int64, currentChunk, totalChunks int)) (*Receipt, error) {
	return u.UploadWithContext(context.Background(), p, r, progress)
}

// UploadWithContext uploads MMCS V1 parts and stops promptly when ctx is cancelled.
func (u *DriveUploader) UploadWithContext(ctx context.Context, p *Prepared, r io.ReaderAt, progress func(sent, total int64, currentChunk, totalChunks int)) (*Receipt, error) {
	return uploadPrepared(ctx, u.s, p.pp, "documentContent/"+NewUUID(), "content", "fileContent", r, progress)
}

func uploadPrepared(ctx context.Context, s *ckSession, pp *preparedPut, recordName, recordType, field string, r io.ReaderAt, progress func(sent, total int64, currentChunk, totalChunks int)) (*Receipt, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	if err := ctx.Err(); err != nil {
		return nil, err
	}
	tok, err := s.assetUploadToken(ctx, pp, recordName, recordType, field)
	if err != nil {
		return nil, err
	}
	logf("upload target host=%s chunks=%d size=%d v1=%v embedded=%v", hostOnly(tok.host), len(pp.chunks), pp.totalLen, pp.v1, len(tok.uploadInfo) > 0)
	var ap *pb.AuthorizePutResponse
	if len(tok.uploadInfo) > 0 {
		ap = &pb.AuthorizePutResponse{}
		if err := proto.Unmarshal(tok.uploadInfo, ap); err != nil {
			return nil, fmt.Errorf("embedded uploadInfo: %w", err)
		}
	} else if ap, err = s.mmcsAuthorizePut(ctx, pp, tok); err != nil {
		return nil, err
	}
	receipts := map[string]string{}
	for _, st := range ap.GetCurrentStates() {
		if st.GetReceipt() != "" {
			receipts[b64(st.GetSignature())] = st.GetReceipt()
		}
	}
	targets := parseTargets(ap)
	if len(targets) == 0 && len(receipts) == 0 {
		return nil, errors.New("authorizePut returned no upload targets")
	}
	confirm := ap.GetConfirmData()
	totalParts := len(targets)

	start := time.Now()
	var sent int64
	for i, tgt := range targets {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		partNum := i + 1
		if progress != nil {
			progress(min(sent, pp.totalLen), pp.totalLen, partNum, totalParts)
		}
		var pr *putResult
		for attempt := 1; ; attempt++ {
			if err := ctx.Err(); err != nil {
				return nil, err
			}
			var onBucketBytes func(int64)
			if progress != nil {
				baseSent := sent
				onBucketBytes = func(inBucket int64) {
					progress(min(baseSent+inBucket, pp.totalLen), pp.totalLen, partNum, totalParts)
				}
			}
			pr, err = putTargetWithContext(ctx, tgt, pp, r, confirm, onBucketBytes)
			if errors.Is(err, context.Canceled) || ctx.Err() != nil {
				return nil, ctx.Err()
			}
			if err == nil && !isRetryable(pr.status) {
				break
			}
			if attempt >= 3 {
				if err != nil {
					return nil, fmt.Errorf("bucket %d/%d: %w", partNum, totalParts, err)
				}
				return nil, fmt.Errorf("bucket %d/%d: HTTP %d", partNum, totalParts, pr.status)
			}
			select {
			case <-ctx.Done():
				return nil, ctx.Err()
			case <-time.After(time.Duration(attempt*2) * time.Second):
			}
		}
		if pr.status == 507 {
			return nil, ErrQuotaExceeded
		}
		if pr.status == 413 {
			return nil, ErrTooLarge
		}
		if pr.status/100 != 2 {
			return nil, fmt.Errorf("bucket %d/%d: HTTP %d", partNum, totalParts, pr.status)
		}
		sent += pr.length
		if progress != nil {
			// sent includes any small FORD blob; never report past 100%.
			progress(min(sent, pp.totalLen), pp.totalLen, partNum, totalParts)
		}
		var got map[string]string
		if tgt.edge {
			if len(pr.body) > 0 {
				got, _ = parsePutComplete(pr.body)
			}
		} else if got, err = s.putComplete(ctx, tok, tgt, pr, confirm); err != nil {
			if errors.Is(err, context.Canceled) || ctx.Err() != nil {
				return nil, ctx.Err()
			}
			return nil, fmt.Errorf("bucket %d/%d: %w", partNum, totalParts, err)
		}
		for k, v := range got {
			receipts[k] = v
		}
	}
	receipt := receipts[b64(pp.totalSig)]
	if receipt == "" {
		return nil, errors.New("upload finished without a receipt for the file")
	}
	logf("native upload ok: %d buckets, %d bytes in %s", len(targets), sent, time.Since(start).Round(time.Second))
	return &Receipt{
		FileChecksum:      b64(pp.totalSig),
		ReferenceChecksum: b64(pp.refSig),
		WrappingKey:       b64(pp.refObj),
		Receipt:           receipt,
		Size:              pp.totalLen,
	}, nil
}

func hostOnly(u string) string {
	if i := strings.Index(u, "//"); i >= 0 {
		u = u[i+2:]
	}
	if j := strings.IndexByte(u, '/'); j >= 0 {
		u = u[:j]
	}
	return u
}
