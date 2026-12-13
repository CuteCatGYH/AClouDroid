package icloudcore

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/pbkdf2"
	"crypto/sha256"
	"encoding/json"
	"errors"
	"fmt"
)

const (
	errCodeMode2DeviceE2EE = "ERR_NOTE_MODE2_DEVICE_E2EE"
	errCodeWrongPassword   = "ERR_NOTE_WRONG_PASSWORD"
	minPBKDF2Iterations    = 1
	maxPBKDF2Iterations    = 5_000_000
)

type noteUnlockResult struct {
	ResultBase
	PlainText string               `json:"plainText,omitempty"`
	Document  *DecodedNoteDocument `json:"document,omitempty"`
}

// UnlockProtectedNoteWithPassword attempts local decryption of a `PasswordProtectedNote`.
// Supports legacy Mode 1 (`CryptoIterationCount > 0`) via PBKDF2-HMAC-SHA256 + RFC 3394 AES-KW + AES-GCM.
// Device-passcode Mode 2 notes (`LockedNotesMode == 2` or `CryptoIterationCount == 0`) require Apple Keychain E2EE
// keys unavailable to web cookie sessions and return structured `ERR_NOTE_MODE2_DEVICE_E2EE`.
func UnlockProtectedNoteWithPassword(inputJSON string) string {
	var in struct {
		Password             string `json:"password"`
		LockedNotesMode      int64  `json:"lockedNotesMode"`
		CryptoSaltB64        string `json:"cryptoSaltB64"`
		CryptoIVB64          string `json:"cryptoIvB64"`
		CryptoTagB64         string `json:"cryptoTagB64"`
		CryptoWrappedKeyB64  string `json:"cryptoWrappedKeyB64"`
		CryptoIterationCount int64  `json:"cryptoIterations"`
		LockedTextDataB64    string `json:"lockedTextDataB64"`
	}
	if err := json.Unmarshal([]byte(inputJSON), &in); err != nil {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	if in.LockedNotesMode == 2 || in.CryptoIterationCount <= 0 {
		return marshalJSONString(noteUnlockResult{
			ResultBase: failBase(
				errCodeMode2DeviceE2EE,
				0,
				"This note uses Apple Device Passcode / iCloud Keychain E2EE (Mode 2) and cannot be decrypted locally with a standalone password.",
			),
		})
	}
	if in.Password == "" {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(errCodeWrongPassword, 0, "Password is required")})
	}

	salt, err := decodeBase64Flexible(in.CryptoSaltB64)
	if err != nil || len(salt) == 0 {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, "Missing CryptoSalt")})
	}
	iv, err := decodeBase64Flexible(in.CryptoIVB64)
	if err != nil || len(iv) < 12 {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, "Invalid CryptoInitializationVector")})
	}
	tag, err := decodeBase64Flexible(in.CryptoTagB64)
	if err != nil || len(tag) != 16 {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, "Invalid CryptoTag")})
	}
	wrappedKey, err := decodeBase64Flexible(in.CryptoWrappedKeyB64)
	if err != nil || len(wrappedKey) < 24 {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, "Invalid CryptoWrappedKey for Mode 1 AES-KW")})
	}
	ciphertext, err := decodeBase64Flexible(in.LockedTextDataB64)
	if err != nil || len(ciphertext) == 0 {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, "Missing encrypted TextData")})
	}

	if in.CryptoIterationCount < minPBKDF2Iterations || in.CryptoIterationCount > maxPBKDF2Iterations {
		return marshalJSONString(noteUnlockResult{
			ResultBase: failBase(ErrCodeParse, 0, fmt.Sprintf("Invalid PBKDF2 iteration count: %d", in.CryptoIterationCount)),
		})
	}

	kek, err := pbkdf2.Key(sha256.New, in.Password, salt, int(in.CryptoIterationCount), 16)
	if err != nil {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, "PBKDF2 failed: "+err.Error())})
	}

	dek, err := aesKeyUnwrapRFC3394(kek, wrappedKey)
	if err != nil {
		return marshalJSONString(noteUnlockResult{
			ResultBase: failBase(errCodeWrongPassword, 0, "Incorrect note password or key unwrap failed"),
		})
	}

	block, err := aes.NewCipher(dek)
	if err != nil {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}
	gcm, err := cipher.NewGCMWithNonceSize(block, len(iv))
	if err != nil {
		return marshalJSONString(noteUnlockResult{ResultBase: failBase(ErrCodeParse, 0, err.Error())})
	}

	sealed := make([]byte, len(ciphertext)+len(tag))
	copy(sealed, ciphertext)
	copy(sealed[len(ciphertext):], tag)

	decrypted, err := gcm.Open(nil, iv, sealed, nil)
	if err != nil {
		return marshalJSONString(noteUnlockResult{
			ResultBase: failBase(errCodeWrongPassword, 0, "Note decryption failed (wrong password or tag mismatch)"),
		})
	}

	doc, decodeErr := decodeTopotextBytes(decrypted)
	if decodeErr != nil {
		return marshalJSONString(noteUnlockResult{
			ResultBase: failBase(ErrCodeParse, 0, fmt.Sprintf("Decrypted note payload invalid: %v", decodeErr)),
		})
	}
	return marshalJSONString(noteUnlockResult{
		ResultBase: okBase(),
		PlainText:  buildReadablePlainText(doc.Paragraphs, doc.PlainText),
		Document:   doc,
	})
}

func decodeTopotextBytes(raw []byte) (*DecodedNoteDocument, error) {
	if len(raw) == 0 {
		return &DecodedNoteDocument{}, nil
	}
	unpacked, err := gunzipIfNeeded(raw)
	if err != nil {
		return nil, err
	}
	fullText, runs, err := parseTopotextDocument(unpacked)
	if err != nil {
		return nil, err
	}
	paragraphs := buildNoteParagraphs(fullText, runs)
	return &DecodedNoteDocument{
		PlainText:  buildReadablePlainText(paragraphs, fullText),
		Paragraphs: paragraphs,
	}, nil
}

// aesKeyUnwrapRFC3394 implements NIST RFC 3394 AES Key Unwrap with standard A6A6A6A6A6A6A6A6 integrity check.
func aesKeyUnwrapRFC3394(kek, wrapped []byte) ([]byte, error) {
	if len(wrapped) < 24 || len(wrapped)%8 != 0 {
		return nil, errors.New("aesKeyUnwrap: wrapped key must be >= 24 bytes and multiple of 8")
	}
	block, err := aes.NewCipher(kek)
	if err != nil {
		return nil, err
	}
	n := (len(wrapped) / 8) - 1
	var a [8]byte
	copy(a[:], wrapped[:8])
	r := make([][8]byte, n)
	for i := 0; i < n; i++ {
		copy(r[i][:], wrapped[(i+1)*8:(i+2)*8])
	}
	var buf [16]byte
	for j := 5; j >= 0; j-- {
		for i := n; i >= 1; i-- {
			t := uint64(n*j + i)
			for k := 0; k < 8; k++ {
				buf[k] = a[k] ^ byte(t>>uint((7-k)*8))
			}
			copy(buf[8:], r[i-1][:])
			block.Decrypt(buf[:], buf[:])
			copy(a[:], buf[:8])
			copy(r[i-1][:], buf[8:])
		}
	}
	for _, b := range a {
		if b != 0xA6 {
			return nil, errors.New("aesKeyUnwrap: integrity check failed")
		}
	}
	plain := make([]byte, n*8)
	for i := 0; i < n; i++ {
		copy(plain[i*8:(i+1)*8], r[i][:])
	}
	return plain, nil
}
