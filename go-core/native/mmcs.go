package native

// MMCS put in the V2 ("FORD") format, the only one the Photos zone's final putComplete accepts
// (V1 returns 400 there; measured 2026-11-25).
//
// V2 in short: every 5 MiB chunk gets a random key, its id is an HMAC of its plaintext hash,
// the chunk keys travel in an AES-SIV encrypted "FORD" blob uploaded as one more chunk, and the
// file signature is derived from a boundary key. Apple's clients take that boundary key from
// the iCloud keychain; ours is derived from a per-install secret. The server does not check it,
// and web + iPhone both download and play such uploads byte-identically (measured).

import (
	"bytes"
	"context"
	"crypto/aes"
	"crypto/cipher"
	"crypto/md5"
	"crypto/sha1"
	"crypto/sha256"
	"encoding/base64"
	"encoding/binary"
	"errors"
	"fmt"
	"io"
	"net/http"
	"time"

	"google.golang.org/protobuf/proto"

	"icloudcore/native/pb"
)

const chunkSize = 5 * 1024 * 1024

type chunkDesc struct {
	id     [21]byte
	key    [33]byte // V2: 0x04-prefixed random chunk key
	v1Key  [17]byte // V1: 0x01 || (sha256[:16] ^ sha256[16:])
	size   int
	offset int64
}

type preparedPut struct {
	v1       bool
	totalSig []byte // V1: 0x01 || sha1(salt || bytes); V2: 0x04 || HMAC(...)[:20]
	totalLen int64
	sha256   []byte // raw 32-byte SHA-256 of the file (computed during preparePutV1WithProgress)
	chunks   []chunkDesc
	refSig   []byte // 0x01 || sha1(refObj); becomes referenceChecksum and PutData.FordSig
	refObj   []byte // V1: 16B KEK; V2: 32B FORD key; becomes wrappingKey
	fordData []byte // V2: encrypted FORD blob
}

// boundaryKey derives the per-install V2 boundary key.
func boundaryKey(secretB64 string) ([]byte, error) {
	secret, err := base64.StdEncoding.DecodeString(secretB64)
	if err != nil || len(secret) < 16 {
		return nil, errors.New("bad boundary secret")
	}
	return hkdfExpand(nil, secret, "iclouddroid v2 boundary key", 32), nil
}

// fileSignatureV2 is the part of V2 preparation that depends only on the bytes and the boundary
// key, so it can be computed for the duplicate check before anything is uploaded.
func fileSignatureV2(hash, bk []byte) (sig, checksum []byte) {
	fileKey := hkdfExpand(nil, bk, "file-key", 0x20)
	checksum = hkdfExpand(nil, fileKey, string(hash), 0x20)
	mac := hmac256(checksum, hash)
	return append([]byte{0x04}, mac[:20]...), checksum
}

// preparePutV2 reads r once: chunk ids, chunk keys, file signature and the FORD blob.
func preparePutV2(r io.ReaderAt, size int64, bk []byte) (*preparedPut, error) {
	return preparePutV2WithProgress(r, size, bk, nil)
}

func preparePutV2WithProgress(r io.ReaderAt, size int64, bk []byte, progress func(read, total int64)) (*preparedPut, error) {
	total := sha256.New()
	total.Write([]byte("com.apple.DataObjectSaltV2"))
	pp := &preparedPut{}
	var fordChunks []*pb.FordChunkItem
	buf := make([]byte, chunkSize)
	var lastReport time.Time
	for off := int64(0); off < size; {
		n := chunkSize
		if rem := size - off; rem < int64(n) {
			n = int(rem)
		}
		if _, err := r.ReadAt(buf[:n], off); err != nil && !(err == io.EOF && n > 0) {
			return nil, fmt.Errorf("read at %d: %w", off, err)
		}
		data := buf[:n]
		total.Write(data)
		var key [33]byte
		copy(key[:], randBytes(33))
		key[0] = 0x04
		exp := hkdfExpand(nil, key[1:], "signature-key", 0x60)
		ph := sha256.Sum256(data)
		mac := hmac256(exp[0x00:0x20], ph[:])
		var id [21]byte
		id[0] = 0x84
		copy(id[1:], mac[:20])
		var lenLE [4]byte
		binary.LittleEndian.PutUint32(lenLE[:], uint32(n))
		fordChunks = append(fordChunks, &pb.FordChunkItem{Key: append([]byte{}, key[:]...), ChunkLen: lenLE[:]})
		pp.chunks = append(pp.chunks, chunkDesc{id: id, key: key, size: n, offset: off})
		off += int64(n)
		if progress != nil {
			now := time.Now()
			if now.Sub(lastReport) >= 150*time.Millisecond || off >= size {
				lastReport = now
				progress(off, size)
			}
		}
	}
	pp.totalLen = size
	sig, checksum := fileSignatureV2(total.Sum(nil), bk)
	pp.totalSig = sig

	fordPlain, err := proto.Marshal(&pb.FordChunk{Item: &pb.FordItem{Chunks: fordChunks, Checksum: checksum}})
	if err != nil {
		return nil, err
	}
	fordKey := randBytes(32)
	sivKey := hkdfExpand([]byte("PCSMMCS2"), fordKey, "", 64)
	iv := randBytes(16)
	enc := sivEncrypt(sivKey, [][]byte{iv, {0x04}}, fordPlain)
	pp.fordData = append(append([]byte{0x04}, iv...), enc...)
	fs := sha1.Sum(fordKey)
	pp.refSig = append([]byte{0x01}, fs[:]...)
	pp.refObj = fordKey
	return pp, nil
}

func genChunkSigV1(chunk []byte) ([21]byte, [17]byte) {
	out := sha256.Sum256(chunk)
	var key [17]byte
	key[0] = 0x01
	for i := 0; i < 16; i++ {
		key[i+1] = out[i] ^ out[i+16]
	}
	inner := sha256.Sum256(out[:])
	var id [21]byte
	id[0] = 0x81
	copy(id[1:], inner[:20])
	return id, key
}

// preparePutV1WithProgress prepares a CloudDocs V1 MMCS upload in a single sequential pass,
// computing the V1 file signature, per-chunk convergent IDs/keys, and file SHA-256 together.
func preparePutV1WithProgress(r io.ReaderAt, size int64, progress func(read, total int64)) (*preparedPut, error) {
	return preparePutV1WithContext(context.Background(), r, size, progress)
}

func preparePutV1WithContext(ctx context.Context, r io.ReaderAt, size int64, progress func(read, total int64)) (*preparedPut, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	totalV1 := sha1.New()
	totalV1.Write([]byte("com.apple.XattrObjectSalt\x00com.apple.DataObjectSalt\x00"))
	totalSHA := sha256.New()
	pp := &preparedPut{v1: true, totalLen: size}
	buf := make([]byte, chunkSize)
	var lastReport time.Time
	for off := int64(0); off < size; {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		n := chunkSize
		if rem := size - off; rem < int64(n) {
			n = int(rem)
		}
		if _, err := r.ReadAt(buf[:n], off); err != nil && !(err == io.EOF && n > 0) {
			return nil, fmt.Errorf("read at %d: %w", off, err)
		}
		data := buf[:n]
		totalV1.Write(data)
		totalSHA.Write(data)
		id, key := genChunkSigV1(data)
		pp.chunks = append(pp.chunks, chunkDesc{id: id, v1Key: key, size: n, offset: off})
		off += int64(n)
		if progress != nil {
			now := time.Now()
			if now.Sub(lastReport) >= 150*time.Millisecond || off >= size {
				lastReport = now
				progress(off, size)
			}
		}
	}
	pp.totalSig = append([]byte{0x01}, totalV1.Sum(nil)...)
	pp.sha256 = totalSHA.Sum(nil)
	pp.refObj = randBytes(16)
	rs := sha1.Sum(pp.refObj)
	pp.refSig = append([]byte{0x01}, rs[:]...)
	return pp, nil
}

// encryptChunkV1 is AES-128-CFB with a zero IV, keyed by v1Key[1:].
func encryptChunkV1(key [17]byte, data []byte) []byte {
	block, err := aes.NewCipher(key[1:])
	if err != nil {
		panic(err)
	}
	out := make([]byte, len(data))
	cipher.NewCFBEncrypter(block, make([]byte, aes.BlockSize)).XORKeyStream(out, data)
	return out
}

func (pp *preparedPut) authorizePut() (*pb.AuthorizePut, error) {
	chunks := make([]*pb.AuthorizePut_PutData_Chunk, len(pp.chunks))
	for i, c := range pp.chunks {
		ch := &pb.AuthorizePut_PutData_Chunk{Sig: append([]byte{}, c.id[:]...), Size: uint32(c.size)}
		if pp.v1 {
			wrapped, err := aesKeyWrap(pp.refObj, c.v1Key[1:])
			if err != nil {
				return nil, err
			}
			ch.EncryptionKey = append([]byte{0x02}, wrapped...)
		}
		chunks[i] = ch
	}
	pd := &pb.AuthorizePut_PutData{
		Sig:    pp.totalSig,
		Token:  proto.String(""), // present-but-empty: the token rides in x-apple-mmcs-auth
		Chunks: chunks,
		Footer: &pb.AuthorizePut_PutData_Footer{
			ChunkCount:  uint32(len(pp.chunks)),
			ProfileType: "kCKProfileTypeFixed",
			F103:        proto.Uint32(0),
			F102:        proto.String("2022-08-11"),
			F104:        proto.String("fxd"),
		},
		FordSig: pp.refSig,
	}
	if !pp.v1 {
		pd.FordDesc = &pb.AuthorizePut_PutData_FordDesc{Len: uint32(len(pp.fordData))}
	}
	return &pb.AuthorizePut{
		Data: []*pb.AuthorizePut_PutData{pd},
		F3:   81,
	}, nil
}

// encryptChunkV2 is AES-256-CTR; key and IV are derived from the chunk key and chunk id.
func encryptChunkV2(c *chunkDesc, data []byte) []byte {
	exp := hkdfExpand(nil, c.key[1:], "signature-key", 0x60)
	id := make([]byte, 40)
	copy(id, c.id[1:])
	binary.LittleEndian.PutUint32(id[32:36], uint32(len(data)))
	h := hmac256(exp[0x20:0x40], id)
	block, err := aes.NewCipher(exp[0x40:0x60])
	if err != nil {
		panic(err)
	}
	out := make([]byte, len(data))
	cipher.NewCTR(block, h[:16]).XORKeyStream(out, data)
	return out
}

func fordIndexID(idx uint32) [21]byte {
	var id [21]byte
	id[0] = 0x7f
	binary.LittleEndian.PutUint32(id[1:5], idx)
	return id
}

type mmcsTarget struct {
	method  string
	url     string
	headers map[string]string
	edge    bool // put-complete-at-edge: the receipt comes back in the PUT body
	chunks  [][21]byte
	authP1  string
	authP2  string
}

func (s *ckSession) mmcsAuthorizePut(ctx context.Context, pp *preparedPut, tok *assetToken) (*pb.AuthorizePutResponse, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	ap, err := pp.authorizePut()
	if err != nil {
		return nil, err
	}
	body, err := proto.Marshal(ap)
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, "POST", tok.host+"/"+tok.container+"/authorizePut", bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	s.applyMMCSHeaders(req, tok.dsid, fmt.Sprintf("%x %d %s", pp.totalSig, pp.totalLen, tok.token))
	resp, err := httpClient(60 * time.Second).Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	raw = maybeGunzip(raw)
	if resp.StatusCode/100 != 2 {
		return nil, fmt.Errorf("authorizePut HTTP %d (%s): %.120q", resp.StatusCode, resp.Header.Get("x-apple-mmcs-error"), raw)
	}
	var out pb.AuthorizePutResponse
	if err := proto.Unmarshal(raw, &out); err != nil {
		return nil, fmt.Errorf("authorizePut reply: %w", err)
	}
	return &out, nil
}

func parseTargets(r *pb.AuthorizePutResponse) []mmcsTarget {
	var out []mmcsTarget
	for _, t := range r.GetTargets() {
		hr := t.GetRequest()
		if hr == nil {
			continue
		}
		port := hr.GetPort()
		if port == 0 {
			port = 443
		}
		tgt := mmcsTarget{
			method:  hr.GetMethod(),
			url:     fmt.Sprintf("%s://%s:%d%s", hr.GetScheme(), hr.GetDomain(), port, hr.GetPath()),
			headers: map[string]string{},
			authP1:  t.GetClAuthP1(),
			authP2:  t.GetClAuthP2(),
		}
		for _, h := range hr.GetHeaders() {
			tgt.headers[h.GetName()] = h.GetValue()
			if h.GetName() == "x-apple-put-complete-at-edge-version" && h.GetValue() == "2" {
				tgt.edge = true
			}
		}
		for _, c := range t.GetChunks() {
			if len(c.GetChunkId()) > 0 {
				var id [21]byte
				copy(id[:], c.GetChunkId())
				tgt.chunks = append(tgt.chunks, id)
			} else if c.FordIndex != nil {
				tgt.chunks = append(tgt.chunks, fordIndexID(c.GetFordIndex()))
			}
		}
		out = append(out, tgt)
	}
	return out
}

type putResult struct {
	status   int
	etag     string
	edgeInfo string
	md5      []byte
	length   int64
	body     []byte
}

type byteProgressReader struct {
	r          io.Reader
	total      int64
	read       int64
	lastUpdate time.Time
	onBytes    func(sentInBucket int64)
}

func (b *byteProgressReader) Read(p []byte) (int, error) {
	n, err := b.r.Read(p)
	if n > 0 {
		b.read += int64(n)
		if b.onBytes != nil {
			now := time.Now()
			if now.Sub(b.lastUpdate) >= 150*time.Millisecond || (b.total > 0 && b.read >= b.total) || err != nil {
				b.lastUpdate = now
				b.onBytes(b.read)
			}
		}
	}
	return n, err
}

// putTarget sends one bucket: its chunks encrypted, in the order the target lists them, plus a
// footer for edge-completed targets. A bucket is ~30 MiB, so it is assembled in memory.
func putTarget(tgt mmcsTarget, pp *preparedPut, r io.ReaderAt, confirmData []byte) (*putResult, error) {
	return putTargetWithProgress(tgt, pp, r, confirmData, nil)
}

func putTargetWithProgress(tgt mmcsTarget, pp *preparedPut, r io.ReaderAt, confirmData []byte, onBytes func(sentInBucket int64)) (*putResult, error) {
	return putTargetWithContext(context.Background(), tgt, pp, r, confirmData, onBytes)
}

func putTargetWithContext(ctx context.Context, tgt mmcsTarget, pp *preparedPut, r io.ReaderAt, confirmData []byte, onBytes func(sentInBucket int64)) (*putResult, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	byID := make(map[[21]byte]*chunkDesc, len(pp.chunks))
	for i := range pp.chunks {
		byID[pp.chunks[i].id] = &pp.chunks[i]
	}
	hasher := md5.New()
	var body bytes.Buffer
	rawBuf := make([]byte, chunkSize)
	for _, id := range tgt.chunks {
		if err := ctx.Err(); err != nil {
			return nil, err
		}
		if id[0] == 0x7f {
			hasher.Write(pp.fordData)
			body.Write(pp.fordData)
			continue
		}
		c, ok := byID[id]
		if !ok {
			return nil, fmt.Errorf("target asks for an unknown chunk")
		}
		raw := rawBuf[:c.size]
		if _, err := r.ReadAt(raw, c.offset); err != nil && !(err == io.EOF) {
			return nil, err
		}
		var enc []byte
		if pp.v1 {
			enc = encryptChunkV1(c.v1Key, raw)
		} else {
			enc = encryptChunkV2(c, raw)
		}
		hasher.Write(enc)
		body.Write(enc)
	}
	sum := hasher.Sum(nil)
	sent := int64(body.Len())
	payload := body.Bytes()
	if tgt.edge {
		footer, err := proto.Marshal(&pb.PutFooter{Md5Sum: sum, ConfirmData: confirmData})
		if err != nil {
			return nil, err
		}
		var lb [4]byte
		binary.BigEndian.PutUint32(lb[:], uint32(len(footer)))
		payload = append(payload, lb[:]...)
		payload = append(payload, footer...)
	}

	var reqBody io.Reader = bytes.NewReader(payload)
	if onBytes != nil {
		reqBody = &byteProgressReader{
			r:       reqBody,
			total:   int64(len(payload)),
			onBytes: onBytes,
		}
	}
	req, err := http.NewRequestWithContext(ctx, tgt.method, tgt.url, reqBody)
	if err != nil {
		return nil, err
	}
	req.ContentLength = int64(len(payload))
	req.Header.Set("x-apple-request-uuid", NewUUID())
	req.Header.Set("user-agent", "IMTransferAgent/1000 CFNetwork/1494.0.7 Darwin/23.4.0")
	for name, val := range tgt.headers {
		switch {
		case name == "Host":
			// The presigned OSS URL signs the bare host; Go would send "host:443" -> 403.
			req.Host = val
		case name == "Content-Length" && tgt.edge:
		default:
			req.Header.Set(name, val)
		}
	}
	resp, err := httpClient(10 * time.Minute).Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	sample, _ := io.ReadAll(io.LimitReader(resp.Body, 64<<10))
	return &putResult{
		status: resp.StatusCode, etag: resp.Header.Get("ETag"), edgeInfo: resp.Header.Get("x-apple-edge-info"),
		md5: sum, length: sent, body: maybeGunzip(sample),
	}, nil
}

func (s *ckSession) putComplete(ctx context.Context, tok *assetToken, tgt mmcsTarget, pr *putResult, confirmData []byte) (map[string]string, error) {
	if ctx == nil {
		ctx = context.Background()
	}
	var edge []*pb.ConfirmResponse_Request_Metric
	if pr.etag != "" {
		edge = append(edge, &pb.ConfirmResponse_Request_Metric{N: "Etag", V: pr.etag})
	}
	if pr.edgeInfo != "" {
		edge = append(edge, &pb.ConfirmResponse_Request_Metric{N: "x-apple-edge-info", V: pr.edgeInfo})
	}
	body, err := proto.Marshal(&pb.ConfirmResponse{
		Inner: []*pb.ConfirmResponse_Request{{
			Url:       tgt.url,
			Status:    uint32(pr.status),
			EdgeInfo:  edge,
			UploadMd5: pr.md5,
			Token:     tgt.authP2,
		}},
		ConfirmData: confirmData,
	})
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, "POST", tok.host+"/"+tok.container+"/putComplete", bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	s.applyMMCSHeaders(req, tok.dsid, fmt.Sprintf("%s %d %s", tgt.authP1, pr.length, tgt.authP2))
	resp, err := httpClient(60 * time.Second).Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	raw, _ := io.ReadAll(resp.Body)
	if resp.StatusCode/100 != 2 {
		return nil, fmt.Errorf("putComplete HTTP %d", resp.StatusCode)
	}
	return parsePutComplete(maybeGunzip(raw))
}

func parsePutComplete(raw []byte) (map[string]string, error) {
	var m pb.PutCompleteResponse
	if err := proto.Unmarshal(raw, &m); err != nil {
		return nil, err
	}
	out := map[string]string{}
	for _, f := range m.GetFinished() {
		if f.GetReceipt() != "" {
			out[b64(f.GetSignature())] = f.GetReceipt()
		}
	}
	return out, nil
}

func isRetryable(status int) bool {
	return status == 408 || status == 429 || status/100 == 5
}
