package icloudcore

// Apple IDMS Web flavour of SRP-6a (2048-bit RFC 5054 group, SHA-256).
//
// Parameters match Apple's idmsa.apple.com /appleauth/auth/signin/{init,complete}:
//   - N = RFC 5054 2048-bit prime (256 bytes), g = 2, H = SHA-256.
//   - k = H(N | pad(g))
//   - u = H(pad(A) | pad(B))
//   - x = H(salt | H(":" | passwordKey)) (Apple omits username from x)
//   - passwordKey = PBKDF2-SHA256(SHA256(password) [or lowercase hex for s2k_fo], salt, iter, 32)
//   - K = H(pad(S))
//   - M1 = H((H(N) xor H(pad(g))) | H(username) | salt | pad(A) | pad(B) | K)
//   - M2 = H(pad(A) | M1 | K)

import (
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"math/big"
)

const webSRPN2048Hex = "ac6bdb41324a9a9bf166de5e1389582faf72b6651987ee07fc3192943db56050a37329cbb4a099ed8193e0757767a13dd52312ab4b03310dcd7f48a9da04fd50e8083969edb767b0cf6095179a163ab3661a05fbd5faaae82918a9962f0b93b855f97993ec975eeaa80d740adbf4ff747359d041d5c33ea71d281e446b14773bca97b43a23fb801676bd207a436c6481f1d2b9078717461a5b9d32e688f87748544523b524b0d57d5ea77a2775d2ecfa032cfbdbf52fb3786160279004e57ae6af874e7303ce53299ccc041c7bc308d82a5698f3a8d0c38271ae35f8e9dbfbb694b5c803d89f7ae435de236d525f54759b65e372fcd68ef20fa7111f9e4aff73"

var (
	webSRPN, _ = new(big.Int).SetString(webSRPN2048Hex, 16)
	webSRPG    = big.NewInt(2)
)

func webSHA256(parts ...[]byte) []byte {
	d := sha256.New()
	for _, p := range parts {
		d.Write(p)
	}
	return d.Sum(nil)
}

func webPadTo(b []byte, n int) []byte {
	if len(b) >= n {
		return b
	}
	out := make([]byte, n)
	copy(out[n-len(b):], b)
	return out
}

func webPBKDF2SHA256(password, salt []byte, iter int) []byte {
	if iter <= 0 {
		iter = 1
	}
	mac := hmac.New(sha256.New, password)
	mac.Write(salt)
	mac.Write([]byte{0, 0, 0, 1})
	u := mac.Sum(nil)
	t := append([]byte(nil), u...)
	for i := 1; i < iter; i++ {
		mac.Reset()
		mac.Write(u)
		u = mac.Sum(nil)
		for j := range t {
			t[j] ^= u[j]
		}
	}
	return t
}

func deriveWebSRPPasswordKey(rawPassword, protocol string, salt []byte, iter int) []byte {
	hashed := webSHA256([]byte(rawPassword))
	in := hashed
	if protocol == "s2k_fo" {
		in = []byte(hex.EncodeToString(hashed))
	}
	return webPBKDF2SHA256(in, salt, iter)
}

type webSRPClient struct {
	a    *big.Int
	aPub []byte // 256-byte padded A
}

type webSRPProof struct {
	M1  []byte
	M2  []byte
	Key []byte
}

func newWebSRPClient() (*webSRPClient, error) {
	raw := make([]byte, 32)
	if _, err := rand.Read(raw); err != nil {
		return nil, err
	}
	a := new(big.Int).SetBytes(raw)
	if a.Sign() == 0 {
		a.SetInt64(1)
	}
	nLen := len(webSRPN.Bytes())
	A := new(big.Int).Exp(webSRPG, a, webSRPN)
	return &webSRPClient{
		a:    a,
		aPub: webPadTo(A.Bytes(), nLen),
	}, nil
}

func (c *webSRPClient) process(username string, passwordKey, salt, bPub []byte) (*webSRPProof, error) {
	B := new(big.Int).SetBytes(bPub)
	if new(big.Int).Mod(B, webSRPN).Sign() == 0 {
		return nil, errors.New("illegal SRP B")
	}

	nBytes := webSRPN.Bytes()
	nLen := len(nBytes)
	aPad := webPadTo(c.aPub, nLen)
	bPad := webPadTo(B.Bytes(), nLen)
	gPad := webPadTo(webSRPG.Bytes(), nLen)

	u := new(big.Int).SetBytes(webSHA256(aPad, bPad))
	if u.Sign() == 0 {
		return nil, errors.New("illegal SRP u")
	}
	k := new(big.Int).SetBytes(webSHA256(nBytes, gPad))
	x := new(big.Int).SetBytes(webSHA256(salt, webSHA256([]byte(":"), passwordKey)))

	gx := new(big.Int).Exp(webSRPG, x, webSRPN)
	kgx := new(big.Int).Mod(new(big.Int).Mul(k, gx), webSRPN)
	base := new(big.Int).Sub(new(big.Int).Add(B, webSRPN), kgx)
	base.Mod(base, webSRPN)
	exp := new(big.Int).Add(c.a, new(big.Int).Mul(u, x))
	S := new(big.Int).Exp(base, exp, webSRPN)
	key := webSHA256(webPadTo(S.Bytes(), nLen))

	hn := webSHA256(nBytes)
	hg := webSHA256(gPad)
	for i := range hg {
		hg[i] ^= hn[i]
	}

	m1 := webSHA256(hg, webSHA256([]byte(username)), salt, aPad, bPad, key)
	m2 := webSHA256(aPad, m1, key)
	return &webSRPProof{M1: m1, M2: m2, Key: key}, nil
}
