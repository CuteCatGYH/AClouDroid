package icloudcore

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/pbkdf2"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"testing"
)

func testAESKeyWrapRFC3394(kek, plain []byte) ([]byte, error) {
	block, err := aes.NewCipher(kek)
	if err != nil {
		return nil, err
	}
	n := len(plain) / 8
	var a [8]byte
	for i := range a {
		a[i] = 0xA6
	}
	r := make([][8]byte, n)
	for i := 0; i < n; i++ {
		copy(r[i][:], plain[i*8:(i+1)*8])
	}
	var buf [16]byte
	for j := 0; j <= 5; j++ {
		for i := 1; i <= n; i++ {
			copy(buf[:8], a[:])
			copy(buf[8:], r[i-1][:])
			block.Encrypt(buf[:], buf[:])
			t := uint64(n*j + i)
			for k := 0; k < 8; k++ {
				a[k] = buf[k] ^ byte(t>>uint((7-k)*8))
			}
			copy(r[i-1][:], buf[8:])
		}
	}
	out := make([]byte, 8+8*n)
	copy(out[:8], a[:])
	for i := 0; i < n; i++ {
		copy(out[8+i*8:], r[i][:])
	}
	return out, nil
}

func TestUnlockProtectedNoteMode1SuccessAndWrongPassword(t *testing.T) {
	password := "MySecretNotesPass123"
	salt := []byte("0123456789abcdef")
	iterations := int64(1000)
	kek, err := pbkdf2.Key(sha256.New, password, salt, int(iterations), 16)
	if err != nil {
		t.Fatalf("pbkdf2: %v", err)
	}
	dek := []byte("fedcba9876543210")
	wrapped, err := testAESKeyWrapRFC3394(kek, dek)
	if err != nil {
		t.Fatalf("wrap: %v", err)
	}

	compressedB64, _, err := encodeNoteDocumentToTopotext(&DecodedNoteDocument{
		Paragraphs: []NoteParagraph{
			{StyleType: NoteStyleTitle, Spans: []NoteSpan{{Text: "Secret Title"}}},
			{StyleType: NoteStyleBody, Spans: []NoteSpan{{Text: "Top secret body"}}},
		},
	}, "", "11223344556677889900aabbccddeeff")
	if err != nil {
		t.Fatalf("encode topotext: %v", err)
	}
	compressedBytes, err := base64.StdEncoding.DecodeString(compressedB64)
	if err != nil {
		t.Fatalf("decode compressed b64: %v", err)
	}

	block, _ := aes.NewCipher(dek)
	iv := []byte("nonce12345678901") // 16-byte nonce matching Apple Notes IV size
	gcm, _ := cipher.NewGCMWithNonceSize(block, len(iv))
	sealed := gcm.Seal(nil, iv, compressedBytes, nil)
	ciphertext := sealed[:len(sealed)-16]
	tag := sealed[len(sealed)-16:]

	payload, _ := json.Marshal(map[string]interface{}{
		"password":            password,
		"lockedNotesMode":     1,
		"cryptoSaltB64":       base64.StdEncoding.EncodeToString(salt),
		"cryptoIvB64":         base64.StdEncoding.EncodeToString(iv),
		"cryptoTagB64":        base64.StdEncoding.EncodeToString(tag),
		"cryptoWrappedKeyB64": base64.StdEncoding.EncodeToString(wrapped),
		"cryptoIterations":    iterations,
		"lockedTextDataB64":   base64.StdEncoding.EncodeToString(ciphertext),
	})

	var okRes noteUnlockResult
	if err := json.Unmarshal([]byte(UnlockProtectedNoteWithPassword(string(payload))), &okRes); err != nil {
		t.Fatalf("unmarshal: %v", err)
	}
	if !okRes.Success || okRes.Document == nil || len(okRes.Document.Paragraphs) < 2 {
		t.Fatalf("expected successful unlock, got %+v", okRes)
	}
	if okRes.Document.Paragraphs[1].Spans[0].Text != "Top secret body" {
		t.Fatalf("unexpected decrypted body: %+v", okRes.Document)
	}

	// Wrong password must fail cleanly with ERR_NOTE_WRONG_PASSWORD.
	badPayload, _ := json.Marshal(map[string]interface{}{
		"password":            "WrongPass",
		"lockedNotesMode":     1,
		"cryptoSaltB64":       base64.StdEncoding.EncodeToString(salt),
		"cryptoIvB64":         base64.StdEncoding.EncodeToString(iv),
		"cryptoTagB64":        base64.StdEncoding.EncodeToString(tag),
		"cryptoWrappedKeyB64": base64.StdEncoding.EncodeToString(wrapped),
		"cryptoIterations":    iterations,
		"lockedTextDataB64":   base64.StdEncoding.EncodeToString(ciphertext),
	})
	var badRes noteUnlockResult
	_ = json.Unmarshal([]byte(UnlockProtectedNoteWithPassword(string(badPayload))), &badRes)
	if badRes.Success || badRes.ErrorCode != errCodeWrongPassword {
		t.Fatalf("expected ERR_NOTE_WRONG_PASSWORD, got %+v", badRes)
	}
}

func TestUnlockProtectedNoteRejectsMode2DeviceE2EE(t *testing.T) {
	payload, _ := json.Marshal(map[string]interface{}{
		"password":         "1234",
		"lockedNotesMode":  2,
		"cryptoIterations": 0,
	})
	var res noteUnlockResult
	_ = json.Unmarshal([]byte(UnlockProtectedNoteWithPassword(string(payload))), &res)
	if res.Success || res.ErrorCode != errCodeMode2DeviceE2EE {
		t.Fatalf("expected ERR_NOTE_MODE2_DEVICE_E2EE, got %+v", res)
	}
}
