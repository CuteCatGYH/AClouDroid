package icloudcore

import (
	"bytes"
	"compress/gzip"
	"compress/zlib"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"io"
	"sort"
	"strings"
	"time"
	"unicode/utf16"
	"unicode/utf8"

	"google.golang.org/protobuf/encoding/protowire"
)

const (
	NoteStyleBody       int32 = -1
	NoteStyleTitle      int32 = 0
	NoteStyleHeading    int32 = 1
	NoteStyleSubheading int32 = 2
	NoteStyleMonospace  int32 = 4
	NoteStyleBulletList int32 = 100
	NoteStyleDashList   int32 = 101
	NoteStyleNumberList int32 = 102
	NoteStyleChecklist  int32 = 103
)

const maxTopotextGunzipBytes = 8 * 1024 * 1024

// NoteSpan represents an inline formatted segment or embedded attachment placeholder inside a paragraph.
type NoteSpan struct {
	Text          string `json:"text,omitempty"`
	Bold          bool   `json:"bold,omitempty"`
	Italic        bool   `json:"italic,omitempty"`
	Underline     bool   `json:"underline,omitempty"`
	Strikethrough bool   `json:"strikethrough,omitempty"`
	Highlight     int32  `json:"highlight,omitempty"`
	Link          string `json:"link,omitempty"`
	ColorHex      string `json:"colorHex,omitempty"`
	AttachmentID  string `json:"attachmentId,omitempty"`
	AttachmentUTI string `json:"attachmentUti,omitempty"`
}

// NoteParagraph represents one visual line/paragraph in an Apple Note.
type NoteParagraph struct {
	StyleType  int32      `json:"styleType"`
	Alignment  int32      `json:"alignment,omitempty"`
	Indent     int32      `json:"indent,omitempty"`
	Blockquote bool       `json:"blockquote,omitempty"`
	TodoUUID   string     `json:"todoUuid,omitempty"`
	TodoDone   bool       `json:"todoDone,omitempty"`
	Spans      []NoteSpan `json:"spans"`
}

// DecodedNoteDocument is the decoded topotext representation of Note.TextDataEncrypted.
type DecodedNoteDocument struct {
	PlainText  string          `json:"plainText"`
	Paragraphs []NoteParagraph `json:"paragraphs"`
}

type rawTodoInfo struct {
	uuid string
	done bool
}

type rawParagraphStyle struct {
	styleType  int32
	alignment  int32
	indent     int32
	blockquote bool
	todo       rawTodoInfo
}

type rawAttributeRun struct {
	length        int
	style         rawParagraphStyle
	bold          bool
	italic        bool
	underline     bool
	strikethrough bool
	highlight     int32
	link          string
	colorHex      string
	attachmentID  string
	attachmentUTI string
}

// DecodeNoteTextData decodes a base64-encoded (optionally gzipped) Apple Notes topotext Document.
func DecodeNoteTextData(base64Str string) (*DecodedNoteDocument, error) {
	raw, err := decodeBase64Flexible(strings.TrimSpace(base64Str))
	if err != nil {
		return nil, fmt.Errorf("base64 decode failed: %w", err)
	}
	if len(raw) == 0 {
		return &DecodedNoteDocument{Paragraphs: []NoteParagraph{}}, nil
	}

	protoBytes, err := gunzipIfNeeded(raw)
	if err != nil {
		return nil, err
	}

	fullText, runs, err := parseTopotextDocument(protoBytes)
	if err != nil {
		return nil, err
	}

	paragraphs := buildNoteParagraphs(fullText, runs)
	plainText := buildReadablePlainText(paragraphs, fullText)
	return &DecodedNoteDocument{
		PlainText:  plainText,
		Paragraphs: paragraphs,
	}, nil
}

// ExtractStringsFromMergeableData tries to decompress a CRDT MergeableDataEncrypted blob
// and collect printable UTF-8 text snippets (used as fallback preview for table CRDT payloads).
func ExtractStringsFromMergeableData(base64Str string) []string {
	raw, err := decodeBase64Flexible(strings.TrimSpace(base64Str))
	if err != nil || len(raw) == 0 {
		return nil
	}
	protoBytes, err := gunzipIfNeeded(raw)
	if err != nil {
		return nil
	}
	var out []string
	seen := make(map[string]struct{})
	collectMergeableStrings(protoBytes, 0, seen, &out)
	return out
}

func collectMergeableStrings(b []byte, depth int, seen map[string]struct{}, out *[]string) {
	if depth > 6 || len(*out) >= 120 {
		return
	}
	orig := b
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return
		}
		b = b[n:]
		switch typ {
		case protowire.VarintType:
			_, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return
			}
			b = b[vn:]
		case protowire.Fixed32Type:
			if len(b) < 4 {
				return
			}
			b = b[4:]
		case protowire.Fixed64Type:
			if len(b) < 8 {
				return
			}
			b = b[8:]
		case protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return
			}
			b = b[bn:]
			if depth >= 2 && num == 2 && len(val) > 0 && utf8.Valid(val) {
				s := strings.ReplaceAll(string(val), "\ufffc", "")
				s = strings.TrimSpace(s)
				if s != "" && isLikelyHumanText(s) {
					if _, ok := seen[s]; !ok {
						seen[s] = struct{}{}
						*out = append(*out, s)
					}
				}
			}
			// Also recurse into nested protobuf messages to discover cell strings.
			if len(val) > 2 && looksLikeProtobuf(val) {
				collectMergeableStrings(val, depth+1, seen, out)
			}
		case protowire.StartGroupType:
			return
		default:
			_ = orig
			return
		}
	}
}

func isLikelyHumanText(s string) bool {
	if len(s) == 0 {
		return false
	}
	controlCount := 0
	for _, r := range s {
		if r < 0x20 && r != '\n' && r != '\r' && r != '\t' {
			controlCount++
		}
	}
	return controlCount == 0
}

func looksLikeProtobuf(b []byte) bool {
	if len(b) < 2 {
		return false
	}
	tmp := b
	steps := 0
	for len(tmp) > 0 && steps < 4 {
		_, typ, n := protowire.ConsumeTag(tmp)
		if n < 0 {
			return false
		}
		tmp = tmp[n:]
		switch typ {
		case protowire.VarintType:
			_, vn := protowire.ConsumeVarint(tmp)
			if vn < 0 {
				return false
			}
			tmp = tmp[vn:]
		case protowire.Fixed32Type:
			if len(tmp) < 4 {
				return false
			}
			tmp = tmp[4:]
		case protowire.Fixed64Type:
			if len(tmp) < 8 {
				return false
			}
			tmp = tmp[8:]
		case protowire.BytesType:
			_, bn := protowire.ConsumeBytes(tmp)
			if bn < 0 {
				return false
			}
			tmp = tmp[bn:]
		default:
			return false
		}
		steps++
	}
	return steps > 0
}

func decodeBase64Flexible(s string) ([]byte, error) {
	if s == "" {
		return nil, nil
	}
	if b, err := base64.StdEncoding.DecodeString(s); err == nil {
		return b, nil
	}
	return base64.RawStdEncoding.DecodeString(s)
}

func gunzipIfNeeded(raw []byte) ([]byte, error) {
	if len(raw) >= 2 && raw[0] == 0x1f && raw[1] == 0x8b {
		zr, err := gzip.NewReader(bytes.NewReader(raw))
		if err != nil {
			return nil, fmt.Errorf("gzip open failed: %w", err)
		}
		defer zr.Close()
		out, err := io.ReadAll(io.LimitReader(zr, maxTopotextGunzipBytes))
		if err != nil {
			return nil, fmt.Errorf("gzip read failed: %w", err)
		}
		return out, nil
	}
	// iCloud Reminders web client compresses TitleDocument/NotesDocument with zlib (e.g. 78 9c)
	// while native iOS/macOS uses gzip (1f 8b). Detect RFC 1950 zlib header (CM=8, FCHECK % 31 == 0).
	if len(raw) >= 2 && (raw[0]&0x0f) == 0x08 && (uint16(raw[0])<<8|uint16(raw[1]))%31 == 0 {
		zr, err := zlib.NewReader(bytes.NewReader(raw))
		if err == nil {
			defer zr.Close()
			out, readErr := io.ReadAll(io.LimitReader(zr, maxTopotextGunzipBytes))
			if readErr == nil && len(out) > 0 {
				return out, nil
			}
		}
	}
	return raw, nil
}

func parseTopotextDocument(b []byte) (string, []rawAttributeRun, error) {
	var containerBytes []byte
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return "", nil, fmt.Errorf("invalid document wire tag")
		}
		b = b[n:]
		switch typ {
		case protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return "", nil, fmt.Errorf("invalid document bytes")
			}
			b = b[bn:]
			if num == 2 {
				containerBytes = val
			}
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return "", nil, fmt.Errorf("invalid document field %d", num)
			}
			b = b[sn:]
		}
	}
	if len(containerBytes) == 0 {
		return "", nil, fmt.Errorf("missing topotext container")
	}
	return parseNoteContainer(containerBytes)
}

func parseNoteContainer(b []byte) (string, []rawAttributeRun, error) {
	var mergeableBytes []byte
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return "", nil, fmt.Errorf("invalid container wire tag")
		}
		b = b[n:]
		switch typ {
		case protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return "", nil, fmt.Errorf("invalid container bytes")
			}
			b = b[bn:]
			if num == 3 {
				mergeableBytes = val
			}
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return "", nil, fmt.Errorf("invalid container field %d", num)
			}
			b = b[sn:]
		}
	}
	if len(mergeableBytes) == 0 {
		return "", nil, nil
	}
	return parseMergeableString(mergeableBytes)
}

func parseMergeableString(b []byte) (string, []rawAttributeRun, error) {
	var fullText string
	var runs []rawAttributeRun
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return "", nil, fmt.Errorf("invalid mergeable string tag")
		}
		b = b[n:]
		switch {
		case num == 2 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return "", nil, fmt.Errorf("invalid text bytes")
			}
			b = b[bn:]
			if !utf8.Valid(val) {
				return "", nil, fmt.Errorf("note text is not valid utf-8")
			}
			fullText = string(val)
		case num == 5 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return "", nil, fmt.Errorf("invalid attribute run bytes")
			}
			b = b[bn:]
			run, err := parseAttributeRun(val)
			if err != nil {
				return "", nil, err
			}
			runs = append(runs, run)
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return "", nil, fmt.Errorf("invalid mergeable string field %d", num)
			}
			b = b[sn:]
		}
	}
	return fullText, runs, nil
}

func parseAttributeRun(b []byte) (rawAttributeRun, error) {
	run := rawAttributeRun{
		style: rawParagraphStyle{styleType: NoteStyleBody},
	}
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return run, fmt.Errorf("invalid attribute run tag")
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return run, fmt.Errorf("invalid attribute run length")
			}
			b = b[vn:]
			run.length = int(v)
		case num == 2 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return run, fmt.Errorf("invalid paragraph style bytes")
			}
			b = b[bn:]
			run.style = parseParagraphStyle(val)
		case num == 5 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return run, fmt.Errorf("invalid fontHints")
			}
			b = b[vn:]
			run.bold = (v & 1) != 0
			run.italic = (v & 2) != 0
		case num == 6 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return run, fmt.Errorf("invalid underlined")
			}
			b = b[vn:]
			run.underline = v != 0
		case num == 7 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return run, fmt.Errorf("invalid strikethrough")
			}
			b = b[vn:]
			run.strikethrough = v != 0
		case num == 9 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return run, fmt.Errorf("invalid link")
			}
			b = b[bn:]
			if utf8.Valid(val) {
				run.link = string(val)
			}
		case num == 10 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return run, fmt.Errorf("invalid color")
			}
			b = b[bn:]
			run.colorHex = parseTopotextColorHex(val)
		case num == 12 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return run, fmt.Errorf("invalid attachment info")
			}
			b = b[bn:]
			run.attachmentID, run.attachmentUTI = parseAttachmentInfo(val)
		case num == 14 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return run, fmt.Errorf("invalid emphasis")
			}
			b = b[vn:]
			run.highlight = int32(v)
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return run, fmt.Errorf("invalid attribute run field %d", num)
			}
			b = b[sn:]
		}
	}
	return run, nil
}

func parseParagraphStyle(b []byte) rawParagraphStyle {
	style := rawParagraphStyle{styleType: NoteStyleBody}
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return style
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return style
			}
			b = b[vn:]
			st := int32(v)
			if st == 3 {
				st = NoteStyleBody
			}
			style.styleType = st
		case num == 2 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return style
			}
			b = b[vn:]
			style.alignment = int32(v)
		case num == 4 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return style
			}
			b = b[vn:]
			style.indent = int32(v)
		case num == 5 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return style
			}
			b = b[bn:]
			style.todo = parseTodoInfo(val)
		case num == 8 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return style
			}
			b = b[vn:]
			style.blockquote = v != 0
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return style
			}
			b = b[sn:]
		}
	}
	return style
}

func parseTodoInfo(b []byte) rawTodoInfo {
	var todo rawTodoInfo
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return todo
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return todo
			}
			b = b[bn:]
			todo.uuid = formatUUIDBytes(val)
		case num == 2 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return todo
			}
			b = b[vn:]
			todo.done = v != 0
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return todo
			}
			b = b[sn:]
		}
	}
	return todo
}

func formatUUIDBytes(b []byte) string {
	if len(b) == 16 {
		return fmt.Sprintf("%x-%x-%x-%x-%x", b[0:4], b[4:6], b[6:8], b[8:10], b[10:16])
	}
	return fmt.Sprintf("%x", b)
}

func parseAttachmentInfo(b []byte) (string, string) {
	var id, uti string
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return id, uti
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return id, uti
			}
			b = b[bn:]
			if utf8.Valid(val) {
				id = string(val)
			}
		case num == 2 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return id, uti
			}
			b = b[bn:]
			if utf8.Valid(val) {
				uti = string(val)
			}
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return id, uti
			}
			b = b[sn:]
		}
	}
	return id, uti
}

func parseTopotextColorHex(b []byte) string {
	var r, g, bl float32
	a := float32(1)
	seenRGB := false
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return ""
		}
		b = b[n:]
		if typ == protowire.Fixed32Type && len(b) >= 4 {
			v, vn := protowire.ConsumeFixed32(b)
			if vn < 0 {
				return ""
			}
			b = b[vn:]
			f := float32frombits(v)
			switch num {
			case 1:
				r = f
				seenRGB = true
			case 2:
				g = f
				seenRGB = true
			case 3:
				bl = f
				seenRGB = true
			case 4:
				a = f
			}
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return ""
			}
			b = b[sn:]
		}
	}
	if !seenRGB {
		return ""
	}
	clampByte := func(v float32) int {
		if v <= 0 {
			return 0
		}
		if v >= 1 {
			return 255
		}
		return int(v*255 + 0.5)
	}
	return fmt.Sprintf("#%02X%02X%02X%02X", clampByte(a), clampByte(r), clampByte(g), clampByte(bl))
}

func float32frombits(u uint32) float32 {
	// Manual IEEE-754 avoids importing math solely for Float32frombits.
	// Wait: math.Float32frombits is zero overhead and crystal clear — let's use simple bit shift? No, math import is tiny and standard.
	return ieee754Float32FromBits(u)
}

func ieee754Float32FromBits(bits uint32) float32 {
	sign := float32(1)
	if (bits >> 31) != 0 {
		sign = -1
	}
	exp := int((bits >> 23) & 0xff)
	mant := bits & 0x7fffff
	if exp == 0 {
		if mant == 0 {
			return 0
		}
		val := float32(mant) / float32(1<<23)
		for i := 0; i < 126; i++ {
			val *= 0.5
		}
		return sign * val
	}
	if exp == 0xff {
		return 1
	}
	val := float32(1) + float32(mant)/float32(1<<23)
	shift := exp - 127
	if shift > 0 {
		for i := 0; i < shift; i++ {
			val *= 2
		}
	} else if shift < 0 {
		for i := 0; i < -shift; i++ {
			val *= 0.5
		}
	}
	return sign * val
}

func buildNoteParagraphs(fullText string, runs []rawAttributeRun) []NoteParagraph {
	units := utf16.Encode([]rune(fullText))
	if len(units) == 0 {
		return []NoteParagraph{}
	}

	type slicedChunk struct {
		text string
		run  rawAttributeRun
	}

	var chunks []slicedChunk
	pos := 0
	for _, run := range runs {
		if run.length <= 0 {
			if run.attachmentID != "" {
				chunks = append(chunks, slicedChunk{text: "", run: run})
			}
			continue
		}
		if pos >= len(units) {
			break
		}
		end := pos + run.length
		if end > len(units) {
			end = len(units)
		}
		text := string(utf16.Decode(units[pos:end]))
		chunks = append(chunks, slicedChunk{text: text, run: run})
		pos = end
	}
	if pos < len(units) {
		chunks = append(chunks, slicedChunk{
			text: string(utf16.Decode(units[pos:])),
			run: rawAttributeRun{
				style: rawParagraphStyle{styleType: NoteStyleBody},
			},
		})
	}

	var paragraphs []NoteParagraph
	var current *NoteParagraph

	ensureCurrent := func(st rawParagraphStyle) *NoteParagraph {
		if current == nil {
			current = &NoteParagraph{
				StyleType:  st.styleType,
				Alignment:  st.alignment,
				Indent:     st.indent,
				Blockquote: st.blockquote,
				TodoUUID:   st.todo.uuid,
				TodoDone:   st.todo.done,
				Spans:      []NoteSpan{},
			}
		} else {
			// Apply non-default paragraph attributes seen in spans of this paragraph.
			if current.StyleType == NoteStyleBody && st.styleType != NoteStyleBody {
				current.StyleType = st.styleType
			}
			if current.Alignment == 0 && st.alignment != 0 {
				current.Alignment = st.alignment
			}
			if current.Indent == 0 && st.indent != 0 {
				current.Indent = st.indent
			}
			if !current.Blockquote && st.blockquote {
				current.Blockquote = true
			}
			if current.TodoUUID == "" && st.todo.uuid != "" {
				current.TodoUUID = st.todo.uuid
				current.TodoDone = st.todo.done
			}
		}
		return current
	}

	flushParagraph := func() {
		if current != nil {
			paragraphs = append(paragraphs, *current)
			current = nil
		}
	}

	for _, c := range chunks {
		parts := strings.Split(c.text, "\n")
		for idx, part := range parts {
			normalized := strings.ReplaceAll(part, "\u2028", "\n")
			hasAttachment := c.run.attachmentID != "" && idx == 0
			isTrailingEmptyAfterNewline := idx > 0 && idx == len(parts)-1 && normalized == "" && !hasAttachment
			if !isTrailingEmptyAfterNewline {
				p := ensureCurrent(c.run.style)
				// Preserve attachment span even if text part is "\ufffc" or empty.
				if hasAttachment {
					cleaned := strings.ReplaceAll(normalized, "\ufffc", "")
					p.Spans = append(p.Spans, NoteSpan{
						Text:          cleaned,
						Bold:          c.run.bold,
						Italic:        c.run.italic,
						Underline:     c.run.underline,
						Strikethrough: c.run.strikethrough,
						Highlight:     c.run.highlight,
						Link:          c.run.link,
						ColorHex:      c.run.colorHex,
						AttachmentID:  c.run.attachmentID,
						AttachmentUTI: c.run.attachmentUTI,
					})
				} else if normalized != "" {
					appendOrMergeSpan(p, NoteSpan{
						Text:          normalized,
						Bold:          c.run.bold,
						Italic:        c.run.italic,
						Underline:     c.run.underline,
						Strikethrough: c.run.strikethrough,
						Highlight:     c.run.highlight,
						Link:          c.run.link,
						ColorHex:      c.run.colorHex,
					})
				}
			}

			if idx < len(parts)-1 {
				flushParagraph()
			}
		}
	}
	flushParagraph()

	// Drop a single trailing empty paragraph created only by the final newline sentinel.
	if len(paragraphs) > 1 {
		last := paragraphs[len(paragraphs)-1]
		if len(last.Spans) == 0 && last.StyleType == NoteStyleBody && last.TodoUUID == "" {
			paragraphs = paragraphs[:len(paragraphs)-1]
		}
	}
	return paragraphs
}

func appendOrMergeSpan(p *NoteParagraph, s NoteSpan) {
	if len(p.Spans) > 0 {
		prev := &p.Spans[len(p.Spans)-1]
		if prev.AttachmentID == "" && s.AttachmentID == "" &&
			prev.Bold == s.Bold &&
			prev.Italic == s.Italic &&
			prev.Underline == s.Underline &&
			prev.Strikethrough == s.Strikethrough &&
			prev.Highlight == s.Highlight &&
			prev.Link == s.Link &&
			prev.ColorHex == s.ColorHex {
			prev.Text += s.Text
			return
		}
	}
	p.Spans = append(p.Spans, s)
}

func buildReadablePlainText(paragraphs []NoteParagraph, fallback string) string {
	if len(paragraphs) == 0 {
		cleaned := strings.ReplaceAll(fallback, "\u2028", "\n")
		cleaned = strings.ReplaceAll(cleaned, "\ufffc", "")
		return strings.TrimRight(cleaned, "\n")
	}
	var b strings.Builder
	for i, p := range paragraphs {
		if i > 0 {
			b.WriteByte('\n')
		}
		for _, sp := range p.Spans {
			if sp.Text != "" {
				b.WriteString(sp.Text)
			}
		}
	}
	return strings.TrimRight(b.String(), "\n")
}

// extractRawTopotextBase64 returns the base64-encoded uncompressed Document protobuf bytes
// from CloudKit's Note.TextDataEncrypted base64 payload.
func extractRawTopotextBase64(base64Str string) (string, error) {
	raw, err := decodeBase64Flexible(strings.TrimSpace(base64Str))
	if err != nil || len(raw) == 0 {
		return "", err
	}
	protoBytes, err := gunzipIfNeeded(raw)
	if err != nil {
		return "", err
	}
	return base64.StdEncoding.EncodeToString(protoBytes), nil
}

// -----------------------------------------------------------------------------
// N2 CRDT topotext Writer & Checklist Toggle
// -----------------------------------------------------------------------------

type crdtTopoID struct {
	replicaIdx uint64
	clock      int64
}

type crdtSubstring struct {
	charID    crdtTopoID
	length    int
	timestamp crdtTopoID
	deleted   bool
	children  []int
}

type crdtClockEntry struct {
	uuid  []byte // 16 bytes
	charC uint64
	attrC uint64
}

type parsedTopotextRaw struct {
	docVersion       uint64
	containerF1      uint64
	containerF2      uint64
	fullText         string
	substrings       []crdtSubstring
	vectorTimestamps []crdtClockEntry
	rawRunsBytes     [][]byte
	runLengths       []int
}

// toggleTodoInTopotext flips the completion state of paragraphIndex in an existing topotext
// document while leaving all text, CRDT substrings, attachments, and untouched paragraphs intact.
func toggleTodoInTopotext(existingRawBase64 string, replicaUUIDHex string, paragraphIndex int, done bool) (compressedB64 string, nextRawB64 string, err error) {
	rawBytes, err := decodeBase64Flexible(strings.TrimSpace(existingRawBase64))
	if err != nil || len(rawBytes) == 0 {
		return "", "", fmt.Errorf("invalid existingRawBase64")
	}
	parsed, err := parseFullTopotextRaw(rawBytes)
	if err != nil {
		return "", "", err
	}
	if len(parsed.rawRunsBytes) == 0 {
		return "", "", fmt.Errorf("note has no attribute runs")
	}

	units := utf16.Encode([]rune(parsed.fullText))
	pos := 0
	curPara := 0
	nowSec := uint64(time.Now().Unix())
	if nowSec == 0 {
		nowSec = 1
	}

	updatedRuns := make([][]byte, 0, len(parsed.rawRunsBytes))
	mutated := false
	for i, runBytes := range parsed.rawRunsBytes {
		runLen := parsed.runLengths[i]
		end := pos + runLen
		if end > len(units) {
			end = len(units)
		}
		chunk := ""
		if pos < end {
			chunk = string(utf16.Decode(units[pos:end]))
		}
		newlines := strings.Count(chunk, "\n")
		touchesPara := curPara == paragraphIndex || (paragraphIndex > curPara && paragraphIndex <= curPara+newlines)
		if touchesPara {
			mutated = true
			updatedRuns = append(updatedRuns, rewriteRunTodoDone(runBytes, done, nowSec))
		} else {
			updatedRuns = append(updatedRuns, runBytes)
		}
		curPara += newlines
		pos = end
	}
	if !mutated {
		return "", "", fmt.Errorf("paragraph index %d out of range", paragraphIndex)
	}

	clientUUID := parseOrRandomUUIDBytes(replicaUUIDHex)
	if !crdtSubstringsHealthy(parsed.substrings, parsed.vectorTimestamps, len(units)) {
		parsed.docVersion, parsed.containerF1, parsed.containerF2 = 0, 0, 0
		parsed.vectorTimestamps, parsed.substrings = buildFreshSingleReplicaCRDT(clientUUID, len(units))
	} else {
		parsed.vectorTimestamps = bumpAttrClock(parsed.vectorTimestamps, parsed.substrings, clientUUID)
	}
	if err := validateTopotextCRDT(parsed.fullText, parsed.substrings, parsed.vectorTimestamps, updatedRuns); err != nil {
		return "", "", err
	}

	protoDoc := marshalTopotextDocumentRaw(
		parsed.docVersion,
		parsed.containerF1,
		parsed.containerF2,
		parsed.fullText,
		parsed.substrings,
		parsed.vectorTimestamps,
		updatedRuns,
	)
	return gzipAndBase64Topotext(protoDoc)
}

// encodeNoteDocumentToTopotext serializes a DecodedNoteDocument into gzipped CloudKit
// TextDataEncrypted base64 bytes, incrementally preserving untouched Apple CRDT substrings
// when existingRawBase64 is supplied.
func encodeNoteDocumentToTopotext(doc *DecodedNoteDocument, existingRawBase64 string, replicaUUIDHex string) (compressedB64 string, rawB64 string, err error) {
	if doc == nil {
		doc = &DecodedNoteDocument{}
	}
	clientUUID := parseOrRandomUUIDBytes(replicaUUIDHex)
	nowSec := uint64(time.Now().Unix())
	if nowSec == 0 {
		nowSec = 1
	}

	var existing *parsedTopotextRaw
	if strings.TrimSpace(existingRawBase64) != "" {
		if rawBytes, decErr := decodeBase64Flexible(strings.TrimSpace(existingRawBase64)); decErr == nil && len(rawBytes) > 0 {
			if p, pErr := parseFullTopotextRaw(rawBytes); pErr == nil {
				existing = p
			}
		}
	}

	fullText, runBytes := buildFullTextAndAttributeRuns(doc, nowSec)
	newUTF16Len := len(utf16.Encode([]rune(fullText)))

	var clks []crdtClockEntry
	var subs []crdtSubstring
	if existing != nil {
		clks, subs = updateCRDTForEdit(existing, fullText, clientUUID)
	} else {
		clks, subs = buildFreshSingleReplicaCRDT(clientUUID, newUTF16Len)
	}
	if err := validateTopotextCRDT(fullText, subs, clks, runBytes); err != nil {
		return "", "", err
	}

	protoDoc := marshalTopotextDocumentRaw(0, 0, 0, fullText, subs, clks, runBytes)
	return gzipAndBase64Topotext(protoDoc)
}

func buildFullTextAndAttributeRuns(doc *DecodedNoteDocument, nowSec uint64) (string, [][]byte) {
	if len(doc.Paragraphs) == 0 {
		return "\n", [][]byte{marshalSingleAttributeRun(1, NoteParagraph{StyleType: NoteStyleBody}, NoteSpan{}, "", nowSec)}
	}

	var textBuf strings.Builder
	var runMsgs [][]byte

	for pIdx, p := range doc.Paragraphs {
		pUUID := parseOrRandomUUIDBytes(p.TodoUUID) // Note: reused only for Todo; paragraph UUID generated below.
		paraUUID := makeRandomUUIDBytes()
		if p.StyleType == NoteStyleChecklist && p.TodoUUID == "" {
			p.TodoUUID = formatUUIDBytes(pUUID)
		}

		paraCharsWritten := 0
		if len(p.Spans) > 0 {
			for _, sp := range p.Spans {
				var spanStr string
				if sp.AttachmentID != "" {
					spanStr = "\ufffc"
				} else {
					spanStr = strings.ReplaceAll(sp.Text, "\n", "\u2028")
				}
				u16Len := len(utf16.Encode([]rune(spanStr)))
				if u16Len <= 0 {
					continue
				}
				textBuf.WriteString(spanStr)
				paraCharsWritten += u16Len
				runMsgs = append(runMsgs, marshalSingleAttributeRun(u16Len, p, sp, string(paraUUID), nowSec))
			}
		}

		// Every paragraph in topotext ends with '\n' carrying its ParagraphStyle
		// (if last paragraph and no text was written, still terminate with '\n' so style persists).
		if pIdx < len(doc.Paragraphs)-1 || paraCharsWritten == 0 || !strings.HasSuffix(textBuf.String(), "\n") {
			textBuf.WriteByte('\n')
			runMsgs = append(runMsgs, marshalSingleAttributeRun(1, p, NoteSpan{}, string(paraUUID), nowSec))
		}
	}

	return textBuf.String(), runMsgs
}

func marshalSingleAttributeRun(u16Len int, p NoteParagraph, sp NoteSpan, paraUUIDBytes string, nowSec uint64) []byte {
	var ps []byte
	if p.StyleType != NoteStyleBody {
		ps = protowire.AppendTag(ps, 1, protowire.VarintType)
		ps = protowire.AppendVarint(ps, uint64(uint32(p.StyleType)))
	}
	if p.Alignment != 0 {
		ps = protowire.AppendTag(ps, 2, protowire.VarintType)
		ps = protowire.AppendVarint(ps, uint64(uint32(p.Alignment)))
	}
	if p.Indent != 0 {
		ps = protowire.AppendTag(ps, 4, protowire.VarintType)
		ps = protowire.AppendVarint(ps, uint64(uint32(p.Indent)))
	}
	if p.StyleType == NoteStyleChecklist {
		todoBytes := marshalTodoProto(parseOrRandomUUIDBytes(p.TodoUUID), p.TodoDone)
		ps = protowire.AppendTag(ps, 5, protowire.BytesType)
		ps = protowire.AppendBytes(ps, todoBytes)
	}
	if p.Blockquote {
		ps = protowire.AppendTag(ps, 8, protowire.VarintType)
		ps = protowire.AppendVarint(ps, 1)
	}
	if len(paraUUIDBytes) == 16 {
		ps = protowire.AppendTag(ps, 9, protowire.BytesType)
		ps = protowire.AppendBytes(ps, []byte(paraUUIDBytes))
	}

	var run []byte
	run = protowire.AppendTag(run, 1, protowire.VarintType)
	run = protowire.AppendVarint(run, uint64(u16Len))
	run = protowire.AppendTag(run, 2, protowire.BytesType)
	run = protowire.AppendBytes(run, ps)

	fontHints := uint64(0)
	if sp.Bold {
		fontHints |= 1
	}
	if sp.Italic {
		fontHints |= 2
	}
	if fontHints != 0 {
		run = protowire.AppendTag(run, 5, protowire.VarintType)
		run = protowire.AppendVarint(run, fontHints)
	}
	if sp.Underline {
		run = protowire.AppendTag(run, 6, protowire.VarintType)
		run = protowire.AppendVarint(run, 1)
	}
	if sp.Strikethrough {
		run = protowire.AppendTag(run, 7, protowire.VarintType)
		run = protowire.AppendVarint(run, 1)
	}
	if sp.Link != "" {
		run = protowire.AppendTag(run, 9, protowire.BytesType)
		run = protowire.AppendString(run, sp.Link)
	}
	if sp.AttachmentID != "" || sp.AttachmentUTI != "" {
		var att []byte
		att = protowire.AppendTag(att, 1, protowire.BytesType)
		att = protowire.AppendString(att, sp.AttachmentID)
		att = protowire.AppendTag(att, 2, protowire.BytesType)
		att = protowire.AppendString(att, sp.AttachmentUTI)
		run = protowire.AppendTag(run, 12, protowire.BytesType)
		run = protowire.AppendBytes(run, att)
	}
	if nowSec > 0 {
		run = protowire.AppendTag(run, 13, protowire.VarintType)
		run = protowire.AppendVarint(run, nowSec)
	}
	if sp.Highlight != 0 {
		run = protowire.AppendTag(run, 14, protowire.VarintType)
		run = protowire.AppendVarint(run, uint64(uint32(sp.Highlight)))
	}
	return run
}

func marshalTodoProto(uuidBytes []byte, done bool) []byte {
	var b []byte
	b = protowire.AppendTag(b, 1, protowire.BytesType)
	b = protowire.AppendBytes(b, uuidBytes)
	b = protowire.AppendTag(b, 2, protowire.VarintType)
	if done {
		b = protowire.AppendVarint(b, 1)
	} else {
		b = protowire.AppendVarint(b, 0)
	}
	return b
}

func rewriteRunTodoDone(runBytes []byte, done bool, nowSec uint64) []byte {
	type rawField struct {
		num protowire.Number
		typ protowire.Type
		raw []byte
	}
	var fields []rawField
	seenTS := false
	orig := runBytes
	for len(orig) > 0 {
		num, typ, n := protowire.ConsumeTag(orig)
		if n < 0 {
			return runBytes
		}
		orig = orig[n:]
		vn := protowire.ConsumeFieldValue(num, typ, orig)
		if vn < 0 {
			return runBytes
		}
		valBytes := orig[:vn]
		orig = orig[vn:]
		if num == 2 && typ == protowire.BytesType {
			psPayload, bn := protowire.ConsumeBytes(valBytes)
			if bn >= 0 {
				updatedPS := rewriteParagraphStyleTodo(psPayload, done)
				var enc []byte
				enc = protowire.AppendTag(enc, 2, protowire.BytesType)
				enc = protowire.AppendBytes(enc, updatedPS)
				fields = append(fields, rawField{num: 2, typ: protowire.BytesType, raw: enc})
				continue
			}
		}
		if num == 13 && typ == protowire.VarintType {
			var enc []byte
			enc = protowire.AppendTag(enc, 13, protowire.VarintType)
			enc = protowire.AppendVarint(enc, nowSec)
			fields = append(fields, rawField{num: 13, typ: protowire.VarintType, raw: enc})
			seenTS = true
			continue
		}
		var enc []byte
		enc = protowire.AppendTag(enc, num, typ)
		enc = append(enc, valBytes...)
		fields = append(fields, rawField{num: num, typ: typ, raw: enc})
	}
	var out []byte
	for _, f := range fields {
		out = append(out, f.raw...)
	}
	if !seenTS {
		out = protowire.AppendTag(out, 13, protowire.VarintType)
		out = protowire.AppendVarint(out, nowSec)
	}
	return out
}

func rewriteParagraphStyleTodo(psBytes []byte, done bool) []byte {
	orig := psBytes
	var out []byte
	seenTodo := false
	for len(orig) > 0 {
		num, typ, n := protowire.ConsumeTag(orig)
		if n < 0 {
			return psBytes
		}
		orig = orig[n:]
		vn := protowire.ConsumeFieldValue(num, typ, orig)
		if vn < 0 {
			return psBytes
		}
		valBytes := orig[:vn]
		orig = orig[vn:]
		if num == 5 && typ == protowire.BytesType {
			todoPayload, bn := protowire.ConsumeBytes(valBytes)
			var uuidBytes []byte
			if bn >= 0 {
				uuidBytes = parseTodoInfo(todoPayload).uuidBytesRaw()
			}
			if len(uuidBytes) != 16 {
				uuidBytes = makeRandomUUIDBytes()
			}
			newTodo := marshalTodoProto(uuidBytes, done)
			out = protowire.AppendTag(out, 5, protowire.BytesType)
			out = protowire.AppendBytes(out, newTodo)
			seenTodo = true
		} else {
			out = protowire.AppendTag(out, num, typ)
			out = append(out, valBytes...)
		}
	}
	if !seenTodo {
		out = protowire.AppendTag(out, 5, protowire.BytesType)
		out = protowire.AppendBytes(out, marshalTodoProto(makeRandomUUIDBytes(), done))
	}
	return out
}

func (t rawTodoInfo) uuidBytesRaw() []byte {
	return parseOrRandomUUIDBytes(t.uuid)
}

func isCRDTStartSentinel(s crdtSubstring) bool {
	return s.charID.replicaIdx == 0 && s.charID.clock == 0 && s.length == 0 && !s.deleted
}

func isCRDTEndSentinel(s crdtSubstring) bool {
	return s.charID.replicaIdx == 0 && s.charID.clock == -1 && s.length == 0 && !s.deleted
}

func cloneSubstrings(subs []crdtSubstring) []crdtSubstring {
	out := make([]crdtSubstring, len(subs))
	for i, s := range subs {
		if len(s.children) > 0 {
			s.children = append([]int(nil), s.children...)
		}
		out[i] = s
	}
	return out
}

func buildFreshSingleReplicaCRDT(clientUUID []byte, textU16Len int) ([]crdtClockEntry, []crdtSubstring) {
	if textU16Len <= 0 {
		subs := []crdtSubstring{
			{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
			{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
		}
		clks := []crdtClockEntry{{uuid: clientUUID, charC: 0, attrC: 1}}
		return clks, subs
	}
	// TopoID.replicaIdx is 1-based into VectorTimestamp; index 0 is reserved for TTZero sentinels.
	subs := []crdtSubstring{
		{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
		{charID: crdtTopoID{1, 0}, length: textU16Len, timestamp: crdtTopoID{1, 0}, children: []int{2}},
		{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
	}
	clks := []crdtClockEntry{
		{uuid: clientUUID, charC: uint64(textU16Len), attrC: 1},
	}
	return clks, subs
}

func updateCRDTForEdit(existing *parsedTopotextRaw, newFullText string, clientUUID []byte) ([]crdtClockEntry, []crdtSubstring) {
	clks := append([]crdtClockEntry(nil), existing.vectorTimestamps...)
	oldSubs := cloneSubstrings(existing.substrings)
	oldUnits := utf16.Encode([]rune(existing.fullText))
	newUnits := utf16.Encode([]rune(newFullText))

	selfIdx, repIdx, charClock, attrClock := ensureReplicaClockSorted(&clks, oldSubs, clientUUID)
	// Guard clocks against any pre-existing substrings owned by this replica.
	for _, s := range oldSubs {
		if s.charID.replicaIdx == repIdx && s.charID.clock >= 0 {
			end := uint64(s.charID.clock) + uint64(maxInt(0, s.length))
			if end > charClock {
				charClock = end
			}
		}
		if s.timestamp.replicaIdx == repIdx && s.timestamp.clock >= 0 {
			nextA := uint64(s.timestamp.clock) + 1
			if nextA > attrClock {
				attrClock = nextA
			}
		}
	}

	healthyExisting := crdtSubstringsHealthy(oldSubs, clks, len(oldUnits))
	if existing.fullText == newFullText && healthyExisting {
		setReplicaClock(&clks, selfIdx, charClock, attrClock+1)
		return clks, oldSubs
	}

	if !healthyExisting {
		tsClock := int64(attrClock)
		setReplicaClock(&clks, selfIdx, charClock+uint64(len(newUnits)), attrClock+1)
		if len(newUnits) == 0 {
			return clks, []crdtSubstring{
				{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
				{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
			}
		}
		return clks, []crdtSubstring{
			{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
			{charID: crdtTopoID{repIdx, int64(charClock)}, length: len(newUnits), timestamp: crdtTopoID{repIdx, tsClock}, children: []int{2}},
			{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
		}
	}

	prefixLen := 0
	for prefixLen < len(oldUnits) && prefixLen < len(newUnits) && oldUnits[prefixLen] == newUnits[prefixLen] {
		prefixLen++
	}
	suffixLen := 0
	for suffixLen < len(oldUnits)-prefixLen && suffixLen < len(newUnits)-prefixLen &&
		oldUnits[len(oldUnits)-1-suffixLen] == newUnits[len(newUnits)-1-suffixLen] {
		suffixLen++
	}

	newMiddleLen := len(newUnits) - prefixLen - suffixLen
	oldDeleteStart := prefixLen
	oldDeleteEnd := len(oldUnits) - suffixLen
	editTsClock := int64(attrClock)

	var resultSubs []crdtSubstring
	resultSubs = append(resultSubs, crdtSubstring{
		charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0},
	})

	cursor := 0
	inserted := false
	insertMid := func() {
		if !inserted && newMiddleLen > 0 {
			inserted = true
			resultSubs = append(resultSubs, crdtSubstring{
				charID:    crdtTopoID{repIdx, int64(charClock)},
				length:    newMiddleLen,
				timestamp: crdtTopoID{repIdx, editTsClock},
				deleted:   false,
			})
			charClock += uint64(newMiddleLen)
		}
	}

	for _, s := range oldSubs {
		if isCRDTStartSentinel(s) || isCRDTEndSentinel(s) {
			continue
		}
		if s.deleted || s.length == 0 {
			if s.length > 0 {
				s.children = nil
				resultSubs = append(resultSubs, s)
			}
			continue
		}
		subStart := cursor
		subEnd := cursor + s.length
		cursor = subEnd

		if subEnd <= oldDeleteStart {
			s.children = nil
			resultSubs = append(resultSubs, s)
			continue
		}
		if subStart >= oldDeleteEnd {
			insertMid()
			s.children = nil
			resultSubs = append(resultSubs, s)
			continue
		}

		// Substring overlaps deleted region [oldDeleteStart, oldDeleteEnd). Split cleanly up to 3 pieces.
		if subStart < oldDeleteStart {
			keepLeft := oldDeleteStart - subStart
			resultSubs = append(resultSubs, crdtSubstring{
				charID:    s.charID,
				length:    keepLeft,
				timestamp: s.timestamp,
				deleted:   false,
			})
		}

		delFrom := maxInt(subStart, oldDeleteStart)
		delTo := minInt(subEnd, oldDeleteEnd)
		if delTo > delFrom {
			offset := delFrom - subStart
			resultSubs = append(resultSubs, crdtSubstring{
				charID:    crdtTopoID{s.charID.replicaIdx, s.charID.clock + int64(offset)},
				length:    delTo - delFrom,
				timestamp: crdtTopoID{repIdx, editTsClock},
				deleted:   true,
			})
			insertMid()
		}

		if subEnd > oldDeleteEnd {
			offset := oldDeleteEnd - subStart
			keepRight := subEnd - oldDeleteEnd
			resultSubs = append(resultSubs, crdtSubstring{
				charID:    crdtTopoID{s.charID.replicaIdx, s.charID.clock + int64(offset)},
				length:    keepRight,
				timestamp: s.timestamp,
				deleted:   false,
			})
		}
	}
	insertMid()

	resultSubs = append(resultSubs, crdtSubstring{
		charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1},
	})

	for i := 0; i < len(resultSubs)-1; i++ {
		resultSubs[i].children = []int{i + 1}
	}
	setReplicaClock(&clks, selfIdx, charClock, attrClock+1)
	return clks, resultSubs
}

func sortAndRemapClocks(clks *[]crdtClockEntry, subs []crdtSubstring) {
	n := len(*clks)
	if n == 0 {
		return
	}
	sorted := true
	for i := 1; i < n; i++ {
		if bytes.Compare((*clks)[i-1].uuid, (*clks)[i].uuid) >= 0 {
			sorted = false
			break
		}
	}
	if sorted {
		return
	}

	type indexedClk struct {
		oldRep uint64
		entry  crdtClockEntry
	}
	arr := make([]indexedClk, n)
	for i, e := range *clks {
		arr[i] = indexedClk{oldRep: uint64(i + 1), entry: e}
	}
	sort.SliceStable(arr, func(i, j int) bool {
		return bytes.Compare(arr[i].entry.uuid, arr[j].entry.uuid) < 0
	})

	remap := make([]uint64, n+1)
	compacted := make([]crdtClockEntry, 0, n)
	for _, item := range arr {
		if l := len(compacted); l > 0 && bytes.Equal(compacted[l-1].uuid, item.entry.uuid) {
			if item.entry.charC > compacted[l-1].charC {
				compacted[l-1].charC = item.entry.charC
			}
			if item.entry.attrC > compacted[l-1].attrC {
				compacted[l-1].attrC = item.entry.attrC
			}
			remap[item.oldRep] = uint64(l)
			continue
		}
		compacted = append(compacted, item.entry)
		remap[item.oldRep] = uint64(len(compacted))
	}
	*clks = compacted
	for k := range subs {
		if r := subs[k].charID.replicaIdx; r > 0 && int(r) < len(remap) {
			subs[k].charID.replicaIdx = remap[r]
		}
		if r := subs[k].timestamp.replicaIdx; r > 0 && int(r) < len(remap) {
			subs[k].timestamp.replicaIdx = remap[r]
		}
	}
}

func ensureReplicaClockSorted(clks *[]crdtClockEntry, subs []crdtSubstring, uuidBytes []byte) (int, uint64, uint64, uint64) {
	sortAndRemapClocks(clks, subs)
	for i, e := range *clks {
		if bytes.Equal(e.uuid, uuidBytes) {
			return i, uint64(i + 1), e.charC, e.attrC
		}
	}
	insertIdx := len(*clks)
	for i, e := range *clks {
		if bytes.Compare(uuidBytes, e.uuid) < 0 {
			insertIdx = i
			break
		}
	}
	*clks = append(*clks, crdtClockEntry{})
	copy((*clks)[insertIdx+1:], (*clks)[insertIdx:])
	(*clks)[insertIdx] = crdtClockEntry{uuid: uuidBytes, charC: 0, attrC: 0}
	threshold := uint64(insertIdx + 1)
	for k := range subs {
		if subs[k].charID.replicaIdx >= threshold {
			subs[k].charID.replicaIdx++
		}
		if subs[k].timestamp.replicaIdx >= threshold {
			subs[k].timestamp.replicaIdx++
		}
	}
	return insertIdx, threshold, 0, 0
}

func bumpAttrClock(clks []crdtClockEntry, subs []crdtSubstring, uuidBytes []byte) []crdtClockEntry {
	out := append([]crdtClockEntry(nil), clks...)
	idx, _, c, a := ensureReplicaClockSorted(&out, subs, uuidBytes)
	setReplicaClock(&out, idx, c, a+1)
	return out
}

func setReplicaClock(clks *[]crdtClockEntry, idx int, charC, attrC uint64) {
	(*clks)[idx].charC = charC
	(*clks)[idx].attrC = attrC
}

func crdtSubstringsHealthy(subs []crdtSubstring, clks []crdtClockEntry, expectedU16Len int) bool {
	return validateSubstringsAndClocks(expectedU16Len, subs, clks) == nil
}

func validateTopotextCRDT(fullText string, subs []crdtSubstring, clks []crdtClockEntry, runMsgs [][]byte) error {
	expectedU16Len := len(utf16.Encode([]rune(fullText)))
	if err := validateSubstringsAndClocks(expectedU16Len, subs, clks); err != nil {
		return err
	}
	runSum := 0
	for i, rm := range runMsgs {
		rl := extractRunLength(rm)
		if rl <= 0 {
			return fmt.Errorf("invalid attribute run[%d] length %d", i, rl)
		}
		runSum += rl
	}
	if runSum != expectedU16Len {
		return fmt.Errorf("attribute run length sum %d != utf16 text length %d", runSum, expectedU16Len)
	}
	return nil
}

func extractRunLength(runBytes []byte) int {
	b := runBytes
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return 0
		}
		b = b[n:]
		if num == 1 && typ == protowire.VarintType {
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return 0
			}
			return int(v)
		}
		sn := protowire.ConsumeFieldValue(num, typ, b)
		if sn < 0 {
			return 0
		}
		b = b[sn:]
	}
	return 0
}

func validateSubstringsAndClocks(expectedU16Len int, subs []crdtSubstring, clks []crdtClockEntry) error {
	if len(clks) == 0 {
		return fmt.Errorf("vector timestamp must not be empty")
	}
	for i, e := range clks {
		if len(e.uuid) != 16 {
			return fmt.Errorf("vector timestamp entry[%d] invalid uuid len %d", i, len(e.uuid))
		}
		if i > 0 && bytes.Compare(clks[i-1].uuid, e.uuid) >= 0 {
			return fmt.Errorf("vector timestamp entries not strictly sorted at %d", i)
		}
	}
	if len(subs) < 2 {
		return fmt.Errorf("substrings missing sentinels (len=%d)", len(subs))
	}
	if !isCRDTStartSentinel(subs[0]) {
		return fmt.Errorf("sub[0] is not start sentinel: cid=%+v len=%d", subs[0].charID, subs[0].length)
	}
	last := len(subs) - 1
	if !isCRDTEndSentinel(subs[last]) {
		return fmt.Errorf("sub[%d] is not end sentinel: cid=%+v len=%d", last, subs[last].charID, subs[last].length)
	}
	if len(subs[last].children) != 0 {
		return fmt.Errorf("end sentinel must have no children")
	}
	for i := 0; i < last; i++ {
		if len(subs[i].children) != 1 || subs[i].children[0] != i+1 {
			return fmt.Errorf("sub[%d] non-linear children %v", i, subs[i].children)
		}
	}

	type charSpan struct {
		start int64
		end   int64
	}
	perRep := make(map[uint64][]charSpan)
	activeSum := 0
	for i := 1; i < last; i++ {
		s := subs[i]
		if s.charID.replicaIdx == 0 || s.charID.replicaIdx > uint64(len(clks)) {
			return fmt.Errorf("sub[%d] invalid charID replicaIdx=%d (vt=%d)", i, s.charID.replicaIdx, len(clks))
		}
		if s.charID.clock < 0 || s.length < 0 {
			return fmt.Errorf("sub[%d] negative clock=%d or length=%d", i, s.charID.clock, s.length)
		}
		repClock := clks[s.charID.replicaIdx-1]
		if uint64(s.charID.clock)+uint64(s.length) > repClock.charC {
			return fmt.Errorf("sub[%d] charID [%d,%d) exceeds charC=%d", i, s.charID.clock, s.charID.clock+int64(s.length), repClock.charC)
		}
		if s.timestamp.replicaIdx == 0 || s.timestamp.replicaIdx > uint64(len(clks)) {
			return fmt.Errorf("sub[%d] invalid timestamp replicaIdx=%d", i, s.timestamp.replicaIdx)
		}
		tsClock := clks[s.timestamp.replicaIdx-1]
		if s.timestamp.clock < 0 || uint64(s.timestamp.clock) >= tsClock.attrC {
			return fmt.Errorf("sub[%d] timestamp clock %d >= attrC=%d", i, s.timestamp.clock, tsClock.attrC)
		}
		perRep[s.charID.replicaIdx] = append(perRep[s.charID.replicaIdx], charSpan{
			start: s.charID.clock,
			end:   s.charID.clock + int64(s.length),
		})
		if !s.deleted {
			activeSum += s.length
		}
	}

	for rep, spans := range perRep {
		sort.Slice(spans, func(i, j int) bool {
			if spans[i].start != spans[j].start {
				return spans[i].start < spans[j].start
			}
			return spans[i].end < spans[j].end
		})
		for i := 1; i < len(spans); i++ {
			if spans[i-1].end > spans[i].start || (spans[i-1].start == spans[i].start && spans[i-1].end == spans[i].end) {
				return fmt.Errorf("overlapping charID intervals on replica %d: %v vs %v", rep, spans[i-1], spans[i])
			}
		}
	}
	if activeSum != expectedU16Len {
		return fmt.Errorf("active substring utf16 sum %d != expected %d", activeSum, expectedU16Len)
	}
	return nil
}

func parseOrRandomUUIDBytes(s string) []byte {
	clean := strings.ReplaceAll(strings.TrimSpace(s), "-", "")
	if len(clean) == 32 {
		if b, err := hex.DecodeString(clean); err == nil && len(b) == 16 {
			return b
		}
	}
	return makeRandomUUIDBytes()
}

func makeRandomUUIDBytes() []byte {
	b := make([]byte, 16)
	_, _ = rand.Read(b)
	b[6] = (b[6] & 0x0f) | 0x40
	b[8] = (b[8] & 0x3f) | 0x80
	return b
}

func parseFullTopotextRaw(docBytes []byte) (*parsedTopotextRaw, error) {
	res := &parsedTopotextRaw{}
	var containerBytes []byte
	b := docBytes
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return nil, fmt.Errorf("invalid document wire")
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return nil, fmt.Errorf("invalid doc version")
			}
			b = b[vn:]
			res.docVersion = v
		case num == 2 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return nil, fmt.Errorf("invalid doc container")
			}
			b = b[bn:]
			containerBytes = val
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return nil, fmt.Errorf("invalid doc field")
			}
			b = b[sn:]
		}
	}
	if len(containerBytes) == 0 {
		return nil, fmt.Errorf("missing container")
	}

	var mergeableBytes []byte
	cb := containerBytes
	for len(cb) > 0 {
		num, typ, n := protowire.ConsumeTag(cb)
		if n < 0 {
			return nil, fmt.Errorf("invalid container tag")
		}
		cb = cb[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(cb)
			if vn < 0 {
				return nil, fmt.Errorf("invalid container f1")
			}
			cb = cb[vn:]
			res.containerF1 = v
		case num == 2 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(cb)
			if vn < 0 {
				return nil, fmt.Errorf("invalid container f2")
			}
			cb = cb[vn:]
			res.containerF2 = v
		case num == 3 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(cb)
			if bn < 0 {
				return nil, fmt.Errorf("invalid container f3")
			}
			cb = cb[bn:]
			mergeableBytes = val
		default:
			sn := protowire.ConsumeFieldValue(num, typ, cb)
			if sn < 0 {
				return nil, fmt.Errorf("invalid container field")
			}
			cb = cb[sn:]
		}
	}

	mb := mergeableBytes
	for len(mb) > 0 {
		num, typ, n := protowire.ConsumeTag(mb)
		if n < 0 {
			return nil, fmt.Errorf("invalid mergeable tag")
		}
		mb = mb[n:]
		switch {
		case num == 2 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(mb)
			if bn < 0 {
				return nil, fmt.Errorf("invalid mergeable text")
			}
			mb = mb[bn:]
			res.fullText = string(val)
		case num == 3 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(mb)
			if bn < 0 {
				return nil, fmt.Errorf("invalid mergeable substring")
			}
			mb = mb[bn:]
			res.substrings = append(res.substrings, parseRawSubstring(val))
		case num == 4 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(mb)
			if bn < 0 {
				return nil, fmt.Errorf("invalid vector timestamp")
			}
			mb = mb[bn:]
			res.vectorTimestamps = parseRawVectorTimestamp(val)
		case num == 5 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(mb)
			if bn < 0 {
				return nil, fmt.Errorf("invalid attribute run")
			}
			mb = mb[bn:]
			res.rawRunsBytes = append(res.rawRunsBytes, append([]byte(nil), val...))
			r, err := parseAttributeRun(val)
			if err != nil {
				return nil, err
			}
			res.runLengths = append(res.runLengths, r.length)
		default:
			sn := protowire.ConsumeFieldValue(num, typ, mb)
			if sn < 0 {
				return nil, fmt.Errorf("invalid mergeable field")
			}
			mb = mb[sn:]
		}
	}
	return res, nil
}

func parseRawSubstring(b []byte) crdtSubstring {
	var s crdtSubstring
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return s
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return s
			}
			b = b[bn:]
			s.charID = parseRawTopoID(val)
		case num == 2 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return s
			}
			b = b[vn:]
			s.length = int(v)
		case num == 3 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return s
			}
			b = b[bn:]
			s.timestamp = parseRawTopoID(val)
		case num == 4 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return s
			}
			b = b[vn:]
			s.deleted = v != 0
		case num == 5 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return s
			}
			b = b[vn:]
			s.children = append(s.children, int(v))
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return s
			}
			b = b[sn:]
		}
	}
	return s
}

func parseRawTopoID(b []byte) crdtTopoID {
	var id crdtTopoID
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return id
		}
		b = b[n:]
		if typ == protowire.VarintType {
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return id
			}
			b = b[vn:]
			if num == 1 {
				id.replicaIdx = v
			} else if num == 2 {
				id.clock = int64(int32(v))
			}
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return id
			}
			b = b[sn:]
		}
	}
	return id
}

func parseRawVectorTimestamp(b []byte) []crdtClockEntry {
	var out []crdtClockEntry
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return out
		}
		b = b[n:]
		if num == 1 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return out
			}
			b = b[bn:]
			out = append(out, parseRawClockEntry(val))
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return out
			}
			b = b[sn:]
		}
	}
	return out
}

func parseRawClockEntry(b []byte) crdtClockEntry {
	var e crdtClockEntry
	clockIdx := 0
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return e
		}
		b = b[n:]
		if num == 1 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return e
			}
			b = b[bn:]
			e.uuid = append([]byte(nil), val...)
		} else if num == 2 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return e
			}
			b = b[bn:]
			cval := parseClockValMsg(val)
			if clockIdx == 0 {
				e.charC = cval
			} else if clockIdx == 1 {
				e.attrC = cval
			}
			clockIdx++
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return e
			}
			b = b[sn:]
		}
	}
	return e
}

func parseClockValMsg(b []byte) uint64 {
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return 0
		}
		b = b[n:]
		if num == 1 && typ == protowire.VarintType {
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return 0
			}
			return v
		}
		sn := protowire.ConsumeFieldValue(num, typ, b)
		if sn < 0 {
			return 0
		}
		b = b[sn:]
	}
	return 0
}

func marshalTopotextDocumentRaw(
	docVer uint64,
	cF1 uint64,
	cF2 uint64,
	fullText string,
	subs []crdtSubstring,
	clks []crdtClockEntry,
	runMsgs [][]byte,
) []byte {
	var ms []byte
	ms = protowire.AppendTag(ms, 2, protowire.BytesType)
	ms = protowire.AppendString(ms, fullText)

	for _, s := range subs {
		var subB []byte
		subB = protowire.AppendTag(subB, 1, protowire.BytesType)
		subB = protowire.AppendBytes(subB, marshalTopoID(s.charID))
		subB = protowire.AppendTag(subB, 2, protowire.VarintType)
		subB = protowire.AppendVarint(subB, uint64(s.length))
		subB = protowire.AppendTag(subB, 3, protowire.BytesType)
		subB = protowire.AppendBytes(subB, marshalTopoID(s.timestamp))
		if s.deleted {
			subB = protowire.AppendTag(subB, 4, protowire.VarintType)
			subB = protowire.AppendVarint(subB, 1)
		}
		for _, ch := range s.children {
			subB = protowire.AppendTag(subB, 5, protowire.VarintType)
			subB = protowire.AppendVarint(subB, uint64(ch))
		}
		ms = protowire.AppendTag(ms, 3, protowire.BytesType)
		ms = protowire.AppendBytes(ms, subB)
	}

	if len(clks) > 0 {
		var vt []byte
		for _, clk := range clks {
			var entryB []byte
			entryB = protowire.AppendTag(entryB, 1, protowire.BytesType)
			entryB = protowire.AppendBytes(entryB, clk.uuid)

			var c0 []byte
			c0 = protowire.AppendTag(c0, 1, protowire.VarintType)
			c0 = protowire.AppendVarint(c0, clk.charC)
			entryB = protowire.AppendTag(entryB, 2, protowire.BytesType)
			entryB = protowire.AppendBytes(entryB, c0)

			var c1 []byte
			c1 = protowire.AppendTag(c1, 1, protowire.VarintType)
			c1 = protowire.AppendVarint(c1, clk.attrC)
			entryB = protowire.AppendTag(entryB, 2, protowire.BytesType)
			entryB = protowire.AppendBytes(entryB, c1)

			vt = protowire.AppendTag(vt, 1, protowire.BytesType)
			vt = protowire.AppendBytes(vt, entryB)
		}
		ms = protowire.AppendTag(ms, 4, protowire.BytesType)
		ms = protowire.AppendBytes(ms, vt)
	}

	for _, rm := range runMsgs {
		ms = protowire.AppendTag(ms, 5, protowire.BytesType)
		ms = protowire.AppendBytes(ms, rm)
	}

	var nc []byte
	nc = protowire.AppendTag(nc, 1, protowire.VarintType)
	nc = protowire.AppendVarint(nc, cF1)
	nc = protowire.AppendTag(nc, 2, protowire.VarintType)
	nc = protowire.AppendVarint(nc, cF2)
	nc = protowire.AppendTag(nc, 3, protowire.BytesType)
	nc = protowire.AppendBytes(nc, ms)

	var doc []byte
	doc = protowire.AppendTag(doc, 1, protowire.VarintType)
	doc = protowire.AppendVarint(doc, docVer)
	doc = protowire.AppendTag(doc, 2, protowire.BytesType)
	doc = protowire.AppendBytes(doc, nc)
	return doc
}

func marshalTopoID(id crdtTopoID) []byte {
	var b []byte
	b = protowire.AppendTag(b, 1, protowire.VarintType)
	b = protowire.AppendVarint(b, id.replicaIdx)
	b = protowire.AppendTag(b, 2, protowire.VarintType)
	if id.clock < 0 {
		b = protowire.AppendVarint(b, uint64(uint32(id.clock)))
	} else {
		b = protowire.AppendVarint(b, uint64(id.clock))
	}
	return b
}

func gzipAndBase64Topotext(protoDoc []byte) (compressedB64 string, rawB64 string, err error) {
	var buf bytes.Buffer
	gz := gzip.NewWriter(&buf)
	if _, err := gz.Write(protoDoc); err != nil {
		return "", "", err
	}
	if err := gz.Close(); err != nil {
		return "", "", err
	}
	return base64.StdEncoding.EncodeToString(buf.Bytes()), base64.StdEncoding.EncodeToString(protoDoc), nil
}

func minInt(a, b int) int {
	if a < b {
		return a
	}
	return b
}

func maxInt(a, b int) int {
	if a > b {
		return a
	}
	return b
}
