package icloudcore

import (
	"bytes"
	"compress/gzip"
	"encoding/base64"
	"encoding/hex"
	"fmt"
	"sort"
	"strings"
	"time"
	"unicode/utf16"
	"unicode/utf8"

	"google.golang.org/protobuf/encoding/protowire"
)

// NoteTableCellModel represents a single cell inside a native Apple Notes table (`com.apple.notes.table`).
type NoteTableCellModel struct {
	PlainText  string          `json:"plainText"`
	Paragraphs []NoteParagraph `json:"paragraphs,omitempty"`
}

// NoteTableModel represents a decoded 2D native table (`ICTable` CRDT).
type NoteTableModel struct {
	RowUuids      []string               `json:"rowUuids,omitempty"`
	ColUuids      []string               `json:"colUuids,omitempty"`
	IsRightToLeft bool                   `json:"isRightToLeft,omitempty"`
	Rows          [][]NoteTableCellModel `json:"rows"`
}

type crdtDocProto struct {
	headerClocks []crdtHeaderClock
	objects      [][]byte
	keys         []string
	types        []string
	uuids        [][]byte
	timestamps   []crdtClockEntry
}

type crdtHeaderClock struct {
	idx   uint64
	clock uint64
}

type crdtObjectVal struct {
	hasInt64  bool
	int64Val  int64
	hasUint64 bool
	uint64Val uint64
	hasDouble bool
	doubleVal float64
	hasStr    bool
	strVal    string
	hasBytes  bool
	bytesVal  []byte
	hasObjIdx bool
	objIdx    uint64
}

type crdtDictEntry struct {
	key crdtObjectVal
	val crdtObjectVal
}

type crdtTypedDictEntry struct {
	keyIdx uint64
	val    crdtObjectVal
}

type crdtOrderedSetAttachment struct {
	index uint64
	uuid  []byte
}

// DecodeTableMergeableData parses a gzipped `Attachment.MergeableDataEncrypted` base64 blob
// into a structured 2D [NoteTableModel] following Apple's `ICTable` / `CRDT::Document` layout.
func DecodeTableMergeableData(rawB64 string) (*NoteTableModel, error) {
	if strings.TrimSpace(rawB64) == "" {
		return nil, fmt.Errorf("empty MergeableDataEncrypted")
	}
	compressed, err := decodeBase64Flexible(rawB64)
	if err != nil {
		return nil, fmt.Errorf("base64 decode table: %w", err)
	}
	unpacked, err := gunzipIfNeeded(compressed)
	if err != nil {
		return nil, fmt.Errorf("gunzip table: %w", err)
	}
	docBytes, err := unwrapVersionedDocToCRDTBytes(unpacked)
	if err != nil {
		return nil, err
	}
	doc, err := parseCRDTDocumentProto(docBytes)
	if err != nil {
		return nil, err
	}
	if len(doc.objects) == 0 {
		return nil, fmt.Errorf("empty CRDT object pool")
	}

	rootFields, err := findICTableRootFields(doc)
	if err != nil {
		return nil, err
	}

	rowOrderIdx, okRows := rootFields["crRows"]
	colOrderIdx, okCols := rootFields["crColumns"]
	cellColsIdx, okCells := rootFields["cellColumns"]
	if !okRows || !okCols || !okCells {
		return nil, fmt.Errorf("missing ICTable required keys (rows=%v cols=%v cells=%v)", okRows, okCols, okCells)
	}

	rowOrderUuids, err := decodeCRDTOrderedSetUUIDs(doc, int(rowOrderIdx))
	if err != nil {
		return nil, fmt.Errorf("decode crRows: %w", err)
	}
	colOrderUuids, err := decodeCRDTOrderedSetUUIDs(doc, int(colOrderIdx))
	if err != nil {
		return nil, fmt.Errorf("decode crColumns: %w", err)
	}
	if len(rowOrderUuids) == 0 || len(colOrderUuids) == 0 {
		return nil, fmt.Errorf("empty table dimensions (%dx%d)", len(rowOrderUuids), len(colOrderUuids))
	}

	colDictEntries, err := parseCRDTDictionaryObj(doc.objects[int(cellColsIdx)])
	if err != nil {
		return nil, fmt.Errorf("decode cellColumns: %w", err)
	}
	// Map colUuidHex -> rowUuidHex -> cellObjIndex
	cellGrid := make(map[string]map[string]int, len(colDictEntries))
	for _, colEntry := range colDictEntries {
		if !colEntry.key.hasObjIdx || !colEntry.val.hasObjIdx {
			continue
		}
		colUUIDHex := resolveUUIDObjectHex(doc, int(colEntry.key.objIdx))
		rowDictObjIdx := int(colEntry.val.objIdx)
		if colUUIDHex == "" || rowDictObjIdx < 0 || rowDictObjIdx >= len(doc.objects) {
			continue
		}
		rowEntries, err := parseCRDTDictionaryObj(doc.objects[rowDictObjIdx])
		if err != nil {
			continue
		}
		rowMap := make(map[string]int, len(rowEntries))
		for _, re := range rowEntries {
			if !re.key.hasObjIdx || !re.val.hasObjIdx {
				continue
			}
			rUUIDHex := resolveUUIDObjectHex(doc, int(re.key.objIdx))
			if rUUIDHex != "" {
				rowMap[rUUIDHex] = int(re.val.objIdx)
			}
		}
		cellGrid[colUUIDHex] = rowMap
	}

	isRTL := false
	if dirObjIdx, ok := rootFields["crTableColumnDirection"]; ok && int(dirObjIdx) < len(doc.objects) {
		dirStr := resolveTableDirection(doc, int(dirObjIdx))
		if strings.Contains(dirStr, "RightToLeft") {
			isRTL = true
		}
	}

	rows := make([][]NoteTableCellModel, len(rowOrderUuids))
	for r, rHex := range rowOrderUuids {
		rowCells := make([]NoteTableCellModel, len(colOrderUuids))
		for c, cHex := range colOrderUuids {
			var cell NoteTableCellModel
			if colMap, ok := cellGrid[cHex]; ok {
				if cellObjIdx, ok2 := colMap[rHex]; ok2 && cellObjIdx >= 0 && cellObjIdx < len(doc.objects) {
					cell = decodeTableCellObject(doc.objects[cellObjIdx])
				}
			}
			rowCells[c] = cell
		}
		rows[r] = rowCells
	}

	return &NoteTableModel{
		RowUuids:      rowOrderUuids,
		ColUuids:      colOrderUuids,
		IsRightToLeft: isRTL,
		Rows:          rows,
	}, nil
}

// BuildTableSummary produces Apple Notes' row-major `SummaryEncrypted` string and flat preview lines.
func BuildTableSummary(t *NoteTableModel) (string, []string) {
	if t == nil || len(t.Rows) == 0 {
		return "", nil
	}
	var lines []string
	for _, row := range t.Rows {
		for _, cell := range row {
			lines = append(lines, cell.PlainText)
		}
	}
	var previewLines []string
	for _, row := range t.Rows {
		parts := make([]string, len(row))
		for c, cell := range row {
			parts[c] = strings.ReplaceAll(strings.TrimSpace(cell.PlainText), "\n", " ")
		}
		joined := strings.TrimSpace(strings.Join(parts, " | "))
		if joined != "" {
			previewLines = append(previewLines, joined)
		}
	}
	return strings.Join(lines, "\n") + "\n", previewLines
}

// UpdateTableMergeableData encodes a [NoteTableModel] into a valid gzipped `VersionedDocument` (`ICTable`),
// preserves stable row/column UUIDs from `existingRawB64` (or `table`), and validates CRDT invariants before returning.
func UpdateTableMergeableData(
	existingRawB64 string,
	replicaHex string,
	table *NoteTableModel,
) (updatedB64 string, summary string, previewLines []string, err error) {
	if table == nil || len(table.Rows) == 0 || len(table.Rows[0]) == 0 {
		return "", "", nil, fmt.Errorf("table must have at least 1 row and 1 column")
	}

	numRows := len(table.Rows)
	numCols := 0
	for _, r := range table.Rows {
		if len(r) > numCols {
			numCols = len(r)
		}
	}
	if numCols == 0 {
		return "", "", nil, fmt.Errorf("table must have at least 1 column")
	}

	norm := &NoteTableModel{
		RowUuids:      make([]string, numRows),
		ColUuids:      make([]string, numCols),
		IsRightToLeft: table.IsRightToLeft,
		Rows:          make([][]NoteTableCellModel, numRows),
	}
	for r := 0; r < numRows; r++ {
		if r < len(table.RowUuids) && isValidUUID32(table.RowUuids[r]) {
			norm.RowUuids[r] = strings.ToLower(table.RowUuids[r])
		} else {
			norm.RowUuids[r] = hex.EncodeToString(makeRandomUUIDBytes())
		}
		norm.Rows[r] = make([]NoteTableCellModel, numCols)
		for c := 0; c < numCols; c++ {
			if c < len(table.Rows[r]) {
				norm.Rows[r][c] = normalizeCellModel(table.Rows[r][c])
			}
		}
	}
	for c := 0; c < numCols; c++ {
		if c < len(table.ColUuids) && isValidUUID32(table.ColUuids[c]) {
			norm.ColUuids[c] = strings.ToLower(table.ColUuids[c])
		} else {
			norm.ColUuids[c] = hex.EncodeToString(makeRandomUUIDBytes())
		}
	}

	// Retain existing replica clock UUIDs when evolving an existing table so Apple Notes merges cleanly.
	var existingClocks []crdtClockEntry
	if strings.TrimSpace(existingRawB64) != "" {
		if rawB, err := decodeBase64Flexible(existingRawB64); err == nil {
			if unpacked, err := gunzipIfNeeded(rawB); err == nil {
				if docBytes, err := unwrapVersionedDocToCRDTBytes(unpacked); err == nil {
					if parsedDoc, err := parseCRDTDocumentProto(docBytes); err == nil {
						existingClocks = parsedDoc.timestamps
					}
				}
			}
		}
	}

	clientUUID := parseOrRandomUUIDBytes(replicaHex)
	var allReplicas []crdtClockEntry
	maxCharClock := uint64(maxInt(numRows, numCols))
	for r := 0; r < numRows; r++ {
		for c := 0; c < numCols; c++ {
			u16 := uint64(len(utf16.Encode([]rune(norm.Rows[r][c].PlainText))))
			if u16 > maxCharClock {
				maxCharClock = u16
			}
		}
	}
	if maxCharClock < 1 {
		maxCharClock = 1
	}

	foundSelf := false
	for _, clk := range existingClocks {
		if len(clk.uuid) != 16 {
			continue
		}
		entry := clk
		if bytes.Equal(clk.uuid, clientUUID) {
			foundSelf = true
			if entry.charC < maxCharClock {
				entry.charC = maxCharClock
			}
			if entry.attrC < 2 {
				entry.attrC = 2
			}
		}
		allReplicas = append(allReplicas, entry)
	}
	if !foundSelf {
		allReplicas = append(allReplicas, crdtClockEntry{
			uuid:  clientUUID,
			charC: maxCharClock,
			attrC: 2,
		})
	}
	sort.Slice(allReplicas, func(i, j int) bool {
		return bytes.Compare(allReplicas[i].uuid, allReplicas[j].uuid) < 0
	})
	selfRepIdx := uint64(1)
	for i, clk := range allReplicas {
		if bytes.Equal(clk.uuid, clientUUID) {
			selfRepIdx = uint64(i + 1)
			break
		}
	}

	// Build canonical CRDT object pool following the captured Apple ICTable structure:
	//   Obj 0: ICTable typed dictionary (identity, cellColumns, crRows, crColumns, crTableColumnDirection)
	//   Obj 1: cellColumns dictionary (colUUIDObj -> rowDictObj)
	//   Obj 2..(1+C): per-column rowDictObj (rowUUIDObj -> cellObj)
	//   Following objects: rowKeyUUIDObjs, colKeyUUIDObjs, cell TTMergeableAttributedString objects,
	//   crRows OrderedSet + order attachment UUID objects, crColumns OrderedSet + order attachment UUID objects,
	//   crTableColumnDirection RegisterLatest -> NSString direction object.
	objects := make([][]byte, 0, 16+numRows*numCols+numRows+numCols)
	addObj := func(raw []byte) int {
		idx := len(objects)
		objects = append(objects, raw)
		return idx
	}

	var uuidTable [][]byte
	addUUID := func(b []byte) int {
		idx := len(uuidTable)
		uuidTable = append(uuidTable, b)
		return idx
	}
	// Slot 0 reserved for table identity UUID (matching observed Apple ICTable uuidTable[0]).
	identityUUID := makeRandomUUIDBytes()
	addUUID(identityUUID)

	keys := []string{
		"identity",
		"cellColumns",
		"UUIDIndex",
		"crRows",
		"crColumns",
		"crTableColumnDirection",
		"self",
	}
	types := []string{
		"com.apple.CRDT.NSNumber",
		"com.apple.CRDT.NSString",
		"com.apple.CRDT.NSUUID",
		"com.apple.CRDT.CRTuple",
		"com.apple.CRDT.CRRegisterMultiValueLeast",
		"com.apple.CRDT.CRRegisterMultiValue",
		"com.apple.CRDT.CRTree",
		"com.apple.CRDT.CRTreeNode",
		"com.apple.CRDT.NSData",
		"com.apple.CRDT.NSDate",
		"com.apple.notes.ICCloudSyncingObjectActivityEvent",
		"com.apple.notes.ICFastSyncSelectionState",
		"com.apple.notes.ICTTAudioRecording",
		"com.apple.notes.ICTTAudioRecording.Fragment",
		"com.apple.notes.ICTTTranscriptSegment",
		"com.apple.notes.CRTable",
		"com.apple.notes.ICTable",
	}

	const (
		typeNSString = 1
		typeNSUUID   = 2
		typeICTable  = 16
		keyIdentity  = 0
		keyCellCols  = 1
		keyUUIDIndex = 2
		keyCrRows    = 3
		keyCrCols    = 4
		keyColDir    = 5
	)

	// Allocate placeholders 0 (ICTable root) and 1 (cellColumns dict).
	objects = append(objects, nil, nil)

	// Create Row Key NSUUID objects.
	rowKeyObjIndices := make([]int, numRows)
	for r := 0; r < numRows; r++ {
		uuidBytes, err := hex.DecodeString(norm.RowUuids[r])
		if err != nil || len(uuidBytes) != 16 {
			uuidBytes = makeRandomUUIDBytes()
			norm.RowUuids[r] = hex.EncodeToString(uuidBytes)
		}
		uIdx := addUUID(uuidBytes)
		rowKeyObjIndices[r] = addObj(marshalCRDTNSUUIDObj(typeNSUUID, keyUUIDIndex, uint64(uIdx)))
	}

	// Create Col Key NSUUID objects + per-column row dictionaries + cell objects.
	colKeyObjIndices := make([]int, numCols)
	colRowDictIndices := make([]int, numCols)
	for c := 0; c < numCols; c++ {
		uuidBytes, err := hex.DecodeString(norm.ColUuids[c])
		if err != nil || len(uuidBytes) != 16 {
			uuidBytes = makeRandomUUIDBytes()
			norm.ColUuids[c] = hex.EncodeToString(uuidBytes)
		}
		uIdx := addUUID(uuidBytes)
		colKeyObjIndices[c] = addObj(marshalCRDTNSUUIDObj(typeNSUUID, keyUUIDIndex, uint64(uIdx)))

		dictEntries := make([]crdtDictEntry, numRows)
		for r := 0; r < numRows; r++ {
			cellBytes := marshalTableCellObject(norm.Rows[r][c], selfRepIdx)
			cellIdx := addObj(cellBytes)
			dictEntries[r] = crdtDictEntry{
				key: crdtObjectVal{hasObjIdx: true, objIdx: uint64(rowKeyObjIndices[r])},
				val: crdtObjectVal{hasObjIdx: true, objIdx: uint64(cellIdx)},
			}
		}
		colRowDictIndices[c] = addObj(marshalCRDTDictionaryObj(dictEntries))
	}

	cellColumnsEntries := make([]crdtDictEntry, numCols)
	for c := 0; c < numCols; c++ {
		cellColumnsEntries[c] = crdtDictEntry{
			key: crdtObjectVal{hasObjIdx: true, objIdx: uint64(colKeyObjIndices[c])},
			val: crdtObjectVal{hasObjIdx: true, objIdx: uint64(colRowDictIndices[c])},
		}
	}
	objects[1] = marshalCRDTDictionaryObj(cellColumnsEntries)

	// crRows OrderedSet + order attachment NSUUID objects.
	rowOrderDictEntries := make([]crdtDictEntry, numRows)
	rowOrderAtts := make([]crdtOrderedSetAttachment, numRows)
	for r := 0; r < numRows; r++ {
		orderUUID := makeRandomUUIDBytes()
		uIdx := addUUID(orderUUID)
		orderUUIDObjIdx := addObj(marshalCRDTNSUUIDObj(typeNSUUID, keyUUIDIndex, uint64(uIdx)))
		rowOrderAtts[r] = crdtOrderedSetAttachment{index: uint64(r), uuid: orderUUID}
		rowOrderDictEntries[r] = crdtDictEntry{
			key: crdtObjectVal{hasObjIdx: true, objIdx: uint64(orderUUIDObjIdx)},
			val: crdtObjectVal{hasObjIdx: true, objIdx: uint64(rowKeyObjIndices[r])},
		}
	}
	crRowsObjIdx := addObj(marshalCRDTOrderedSetObj(rowOrderAtts, rowOrderDictEntries, selfRepIdx))

	// crColumns OrderedSet + order attachment NSUUID objects.
	colOrderDictEntries := make([]crdtDictEntry, numCols)
	colOrderAtts := make([]crdtOrderedSetAttachment, numCols)
	for c := 0; c < numCols; c++ {
		orderUUID := makeRandomUUIDBytes()
		uIdx := addUUID(orderUUID)
		orderUUIDObjIdx := addObj(marshalCRDTNSUUIDObj(typeNSUUID, keyUUIDIndex, uint64(uIdx)))
		colOrderAtts[c] = crdtOrderedSetAttachment{index: uint64(c), uuid: orderUUID}
		colOrderDictEntries[c] = crdtDictEntry{
			key: crdtObjectVal{hasObjIdx: true, objIdx: uint64(orderUUIDObjIdx)},
			val: crdtObjectVal{hasObjIdx: true, objIdx: uint64(colKeyObjIndices[c])},
		}
	}
	crColsObjIdx := addObj(marshalCRDTOrderedSetObj(colOrderAtts, colOrderDictEntries, selfRepIdx))

	// Direction RegisterLatest -> NSString.
	dirStr := "CRTableColumnDirectionLeftToRight"
	if norm.IsRightToLeft {
		dirStr = "CRTableColumnDirectionRightToLeft"
	}
	dirValObjIdx := addObj(marshalCRDTTypedStrObj(typeNSString, 6, dirStr))
	dirRegObjIdx := addObj(marshalCRDTRegisterLatestObj(uint64(dirValObjIdx)))

	// Fill Root ICTable (Obj 0).
	objects[0] = marshalICTableRootObj(
		typeICTable,
		keyIdentity,
		keyCellCols, 1,
		keyCrRows, uint64(crRowsObjIdx),
		keyCrCols, uint64(crColsObjIdx),
		keyColDir, uint64(dirRegObjIdx),
	)

	headerClocks := make([]crdtHeaderClock, 0, len(allReplicas)+1)
	headerClocks = append(headerClocks, crdtHeaderClock{idx: 0, clock: 1})
	for i := range allReplicas {
		headerClocks = append(headerClocks, crdtHeaderClock{idx: uint64(i + 1), clock: 1})
	}

	rawDoc := marshalCRDTDocumentProto(headerClocks, objects, keys, types, uuidTable, allReplicas)
	rawVersioned := wrapCRDTBytesToVersionedDoc(rawDoc)

	var gzBuf bytes.Buffer
	zw := gzip.NewWriter(&gzBuf)
	if _, err := zw.Write(rawVersioned); err != nil {
		return "", "", nil, fmt.Errorf("gzip write table: %w", err)
	}
	if err := zw.Close(); err != nil {
		return "", "", nil, fmt.Errorf("gzip close table: %w", err)
	}
	updatedB64 = base64.StdEncoding.EncodeToString(gzBuf.Bytes())

	// Mandatory pre-write validation: verify the generated MergeableDataEncrypted roundtrips cleanly.
	if err := validateTableMergeableData(updatedB64, norm); err != nil {
		return "", "", nil, err
	}

	summary, previewLines = BuildTableSummary(norm)
	return updatedB64, summary, previewLines, nil
}

func validateTableMergeableData(rawB64 string, expected *NoteTableModel) error {
	decoded, err := DecodeTableMergeableData(rawB64)
	if err != nil {
		return fmt.Errorf("table CRDT self-check decode failed: %w", err)
	}
	if len(decoded.Rows) != len(expected.Rows) {
		return fmt.Errorf("table CRDT self-check row count mismatch: %d != %d", len(decoded.Rows), len(expected.Rows))
	}
	for r := range expected.Rows {
		if len(decoded.Rows[r]) != len(expected.Rows[r]) {
			return fmt.Errorf("table CRDT self-check col count mismatch at row %d", r)
		}
		for c := range expected.Rows[r] {
			if decoded.Rows[r][c].PlainText != expected.Rows[r][c].PlainText {
				return fmt.Errorf("table CRDT self-check cell (%d,%d) mismatch", r, c)
			}
		}
	}
	return nil
}

func normalizeCellModel(cell NoteTableCellModel) NoteTableCellModel {
	if len(cell.Paragraphs) > 0 {
		plain := deriveCellPlainTextFromParagraphs(cell.Paragraphs)
		return NoteTableCellModel{
			PlainText:  plain,
			Paragraphs: cell.Paragraphs,
		}
	}
	cleanText := strings.ReplaceAll(cell.PlainText, "\r\n", "\n")
	if cleanText == "" {
		return NoteTableCellModel{PlainText: ""}
	}
	lines := strings.Split(cleanText, "\n")
	paras := make([]NoteParagraph, len(lines))
	for i, line := range lines {
		var spans []NoteSpan
		if line != "" {
			spans = []NoteSpan{{Text: line}}
		}
		paras[i] = NoteParagraph{
			StyleType: NoteStyleBody,
			Spans:     spans,
		}
	}
	return NoteTableCellModel{
		PlainText:  cleanText,
		Paragraphs: paras,
	}
}

func deriveCellPlainTextFromParagraphs(paras []NoteParagraph) string {
	lines := make([]string, len(paras))
	for i, p := range paras {
		var sb strings.Builder
		for _, sp := range p.Spans {
			sb.WriteString(sp.Text)
		}
		lines[i] = sb.String()
	}
	return strings.Join(lines, "\n")
}

// ---------------------------------------------------------------------------
// Wire-level Protobuf Decoding Helpers for VersionedDocument & CRDT::Document
// ---------------------------------------------------------------------------

func unwrapVersionedDocToCRDTBytes(b []byte) ([]byte, error) {
	var container []byte
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return nil, fmt.Errorf("invalid VersionedDocument tag")
		}
		b = b[n:]
		if num == 2 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return nil, fmt.Errorf("invalid VersionedDocument container bytes")
			}
			b = b[bn:]
			container = val
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return nil, fmt.Errorf("invalid VersionedDocument field %d", num)
			}
			b = b[sn:]
		}
	}
	if len(container) == 0 {
		return nil, fmt.Errorf("missing VersionedDocument container")
	}
	for len(container) > 0 {
		num, typ, n := protowire.ConsumeTag(container)
		if n < 0 {
			return nil, fmt.Errorf("invalid MergeableDataProto tag")
		}
		container = container[n:]
		if num == 3 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(container)
			if bn < 0 {
				return nil, fmt.Errorf("invalid CRDT::Document bytes")
			}
			return val, nil
		}
		sn := protowire.ConsumeFieldValue(num, typ, container)
		if sn < 0 {
			return nil, fmt.Errorf("invalid MergeableDataProto field %d", num)
		}
		container = container[sn:]
	}
	return nil, fmt.Errorf("missing CRDT::Document in VersionedDocument")
}

func wrapCRDTBytesToVersionedDoc(crdtBytes []byte) []byte {
	var container []byte
	container = protowire.AppendTag(container, 1, protowire.VarintType)
	container = protowire.AppendVarint(container, 0)
	container = protowire.AppendTag(container, 2, protowire.VarintType)
	container = protowire.AppendVarint(container, 0)
	container = protowire.AppendTag(container, 3, protowire.BytesType)
	container = protowire.AppendBytes(container, crdtBytes)

	var outer []byte
	outer = protowire.AppendTag(outer, 1, protowire.VarintType)
	outer = protowire.AppendVarint(outer, 0)
	outer = protowire.AppendTag(outer, 2, protowire.BytesType)
	outer = protowire.AppendBytes(outer, container)
	return outer
}

func parseCRDTDocumentProto(b []byte) (crdtDocProto, error) {
	var doc crdtDocProto
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return doc, fmt.Errorf("invalid CRDT::Document tag")
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return doc, fmt.Errorf("invalid f1 clock")
			}
			b = b[bn:]
			doc.headerClocks = parseHeaderClocks(val)
		case num == 3 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return doc, fmt.Errorf("invalid crdtObject bytes")
			}
			b = b[bn:]
			doc.objects = append(doc.objects, val)
		case num == 4 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return doc, fmt.Errorf("invalid keyTable bytes")
			}
			b = b[bn:]
			doc.keys = append(doc.keys, string(val))
		case num == 5 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return doc, fmt.Errorf("invalid typeTable bytes")
			}
			b = b[bn:]
			doc.types = append(doc.types, string(val))
		case num == 6 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return doc, fmt.Errorf("invalid uuidTable bytes")
			}
			b = b[bn:]
			doc.uuids = append(doc.uuids, append([]byte(nil), val...))
		case num == 7 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return doc, fmt.Errorf("invalid vectorTimestamp")
			}
			b = b[bn:]
			doc.timestamps = parseRawVectorTimestamp(val)
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return doc, fmt.Errorf("invalid CRDT::Document field %d", num)
			}
			b = b[sn:]
		}
	}
	return doc, nil
}

func parseHeaderClocks(b []byte) []crdtHeaderClock {
	var out []crdtHeaderClock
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
			var hc crdtHeaderClock
			tmp := val
			for len(tmp) > 0 {
				fn, ft, fnN := protowire.ConsumeTag(tmp)
				if fnN < 0 {
					break
				}
				tmp = tmp[fnN:]
				if ft == protowire.VarintType {
					v, vn := protowire.ConsumeVarint(tmp)
					if vn < 0 {
						break
					}
					tmp = tmp[vn:]
					if fn == 1 {
						hc.idx = v
					} else if fn == 2 {
						hc.clock = v
					}
				} else {
					sn := protowire.ConsumeFieldValue(fn, ft, tmp)
					if sn < 0 {
						break
					}
					tmp = tmp[sn:]
				}
			}
			out = append(out, hc)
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

func findICTableRootFields(doc crdtDocProto) (map[string]uint64, error) {
	for _, obj := range doc.objects {
		f13Payload, ok := extractSubMessageField(obj, 13)
		if !ok {
			continue
		}
		typeIdx, entries := parseCRDTTypedObject(f13Payload)
		isICTable := int(typeIdx) >= 0 && int(typeIdx) < len(doc.types) &&
			strings.HasSuffix(doc.types[int(typeIdx)], "Table")
		fieldMap := make(map[string]uint64, len(entries))
		for _, e := range entries {
			if int(e.keyIdx) < len(doc.keys) && e.val.hasObjIdx {
				fieldMap[doc.keys[int(e.keyIdx)]] = e.val.objIdx
			}
		}
		if isICTable || (fieldMap["crRows"] != 0 && fieldMap["crColumns"] != 0) {
			return fieldMap, nil
		}
	}
	return nil, fmt.Errorf("ICTable object not found in CRDT document")
}

func decodeCRDTOrderedSetUUIDs(doc crdtDocProto, objIdx int) ([]string, error) {
	if objIdx < 0 || objIdx >= len(doc.objects) {
		return nil, fmt.Errorf("orderedSet objIdx out of range: %d", objIdx)
	}
	f16Payload, ok := extractSubMessageField(doc.objects[objIdx], 16)
	if !ok {
		return nil, fmt.Errorf("object %d is not OrderedSet (missing f16)", objIdx)
	}
	var outerF1Bytes, outerDictBytes []byte
	tmp := f16Payload
	for len(tmp) > 0 {
		num, typ, n := protowire.ConsumeTag(tmp)
		if n < 0 {
			return nil, fmt.Errorf("invalid OrderedSet tag")
		}
		tmp = tmp[n:]
		if typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(tmp)
			if bn < 0 {
				return nil, fmt.Errorf("invalid OrderedSet bytes")
			}
			tmp = tmp[bn:]
			if num == 1 {
				outerF1Bytes = val
			} else if num == 2 {
				outerDictBytes = val
			}
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, tmp)
			if sn < 0 {
				return nil, fmt.Errorf("invalid OrderedSet field")
			}
			tmp = tmp[sn:]
		}
	}

	// Inside f16.f1: f1 = AttachmentOrderedSetContent { f1: TTMergeableString, f2: Attachment[] }, f2 = CRDictionary.
	var contentBytes, innerDictBytes []byte
	for len(outerF1Bytes) > 0 {
		num, typ, n := protowire.ConsumeTag(outerF1Bytes)
		if n < 0 {
			return nil, fmt.Errorf("invalid OrderedSet f1 tag")
		}
		outerF1Bytes = outerF1Bytes[n:]
		if typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(outerF1Bytes)
			if bn < 0 {
				return nil, fmt.Errorf("invalid OrderedSet f1 bytes")
			}
			outerF1Bytes = outerF1Bytes[bn:]
			if num == 1 {
				contentBytes = val
			} else if num == 2 {
				innerDictBytes = val
			}
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, outerF1Bytes)
			if sn < 0 {
				return nil, fmt.Errorf("invalid OrderedSet f1 field")
			}
			outerF1Bytes = outerF1Bytes[sn:]
		}
	}

	// Parse ordered attachment indices from f16.f1.f1.
	var textU16Len int
	var atts []crdtOrderedSetAttachment
	for len(contentBytes) > 0 {
		num, typ, n := protowire.ConsumeTag(contentBytes)
		if n < 0 {
			return nil, fmt.Errorf("invalid OrderedSet content tag")
		}
		contentBytes = contentBytes[n:]
		if typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(contentBytes)
			if bn < 0 {
				return nil, fmt.Errorf("invalid OrderedSet content bytes")
			}
			contentBytes = contentBytes[bn:]
			if num == 1 {
				textStr, _, err := parseMergeableString(val)
				if err == nil {
					textU16Len = len(utf16.Encode([]rune(textStr)))
				}
			} else if num == 2 {
				att := parseOrderedSetAttachment(val)
				if len(att.uuid) == 16 {
					atts = append(atts, att)
				}
			}
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, contentBytes)
			if sn < 0 {
				return nil, fmt.Errorf("invalid OrderedSet content field")
			}
			contentBytes = contentBytes[sn:]
		}
	}

	sort.SliceStable(atts, func(i, j int) bool {
		return atts[i].index < atts[j].index
	})

	// Build attachmentUUIDHex -> targetRowOrColKeyUUIDHex from f16.f1.f2 (falling back to f16.f2).
	attToKey := map[string]string{}
	dictSource := innerDictBytes
	if len(dictSource) == 0 {
		dictSource = outerDictBytes
	}
	if len(dictSource) > 0 {
		entries, err := parseCRDTDictionaryBody(dictSource)
		if err == nil {
			for _, e := range entries {
				if !e.key.hasObjIdx || !e.val.hasObjIdx {
					continue
				}
				attHex := resolveUUIDObjectHex(doc, int(e.key.objIdx))
				targetHex := resolveUUIDObjectHex(doc, int(e.val.objIdx))
				if attHex != "" && targetHex != "" {
					attToKey[attHex] = targetHex
				}
			}
		}
	}

	var ordered []string
	seen := map[string]bool{}
	for _, att := range atts {
		if textU16Len > 0 && int(att.index) >= textU16Len {
			continue
		}
		attHex := strings.ToLower(hex.EncodeToString(att.uuid))
		keyHex := attToKey[attHex]
		if keyHex == "" {
			keyHex = attHex
		}
		if !seen[keyHex] {
			seen[keyHex] = true
			ordered = append(ordered, keyHex)
		}
	}
	return ordered, nil
}

func parseOrderedSetAttachment(b []byte) crdtOrderedSetAttachment {
	var att crdtOrderedSetAttachment
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return att
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return att
			}
			b = b[vn:]
			att.index = v
		case num == 2 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return att
			}
			b = b[bn:]
			att.uuid = append([]byte(nil), val...)
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return att
			}
			b = b[sn:]
		}
	}
	return att
}

func resolveUUIDObjectHex(doc crdtDocProto, objIdx int) string {
	if objIdx < 0 || objIdx >= len(doc.objects) {
		return ""
	}
	obj := doc.objects[objIdx]
	if f13, ok := extractSubMessageField(obj, 13); ok {
		_, entries := parseCRDTTypedObject(f13)
		for _, e := range entries {
			if e.val.hasUint64 && int(e.val.uint64Val) < len(doc.uuids) {
				return strings.ToLower(hex.EncodeToString(doc.uuids[int(e.val.uint64Val)]))
			}
			if e.val.hasBytes && len(e.val.bytesVal) == 16 {
				return strings.ToLower(hex.EncodeToString(e.val.bytesVal))
			}
		}
	}
	if f6, ok := extractSubMessageField(obj, 6); ok {
		val := parseCRDTObjectVal(f6)
		if val.hasObjIdx {
			return resolveUUIDObjectHex(doc, int(val.objIdx))
		}
	}
	return ""
}

func resolveTableDirection(doc crdtDocProto, regObjIdx int) string {
	if regObjIdx < 0 || regObjIdx >= len(doc.objects) {
		return ""
	}
	obj := doc.objects[regObjIdx]
	f1, ok := extractSubMessageField(obj, 1)
	if !ok {
		return ""
	}
	tmp := f1
	for len(tmp) > 0 {
		num, typ, n := protowire.ConsumeTag(tmp)
		if n < 0 {
			return ""
		}
		tmp = tmp[n:]
		if num == 2 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(tmp)
			if bn < 0 {
				return ""
			}
			tmp = tmp[bn:]
			v := parseCRDTObjectVal(val)
			if v.hasObjIdx && int(v.objIdx) < len(doc.objects) {
				strObj := doc.objects[int(v.objIdx)]
				if f13, ok2 := extractSubMessageField(strObj, 13); ok2 {
					_, entries := parseCRDTTypedObject(f13)
					for _, e := range entries {
						if e.val.hasStr && e.val.strVal != "" {
							return e.val.strVal
						}
					}
				}
			}
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, tmp)
			if sn < 0 {
				return ""
			}
			tmp = tmp[sn:]
		}
	}
	return ""
}

func decodeTableCellObject(objBytes []byte) NoteTableCellModel {
	f10, ok := extractSubMessageField(objBytes, 10)
	if !ok {
		return NoteTableCellModel{}
	}
	fullText, runs, err := parseMergeableString(f10)
	if err != nil {
		return NoteTableCellModel{}
	}
	paragraphs := buildNoteParagraphs(fullText, runs)
	return NoteTableCellModel{
		PlainText:  deriveCellPlainTextFromParagraphs(paragraphs),
		Paragraphs: paragraphs,
	}
}

func extractSubMessageField(b []byte, targetNum protowire.Number) ([]byte, bool) {
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return nil, false
		}
		b = b[n:]
		if num == targetNum && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return nil, false
			}
			return val, true
		}
		sn := protowire.ConsumeFieldValue(num, typ, b)
		if sn < 0 {
			return nil, false
		}
		b = b[sn:]
	}
	return nil, false
}

func parseCRDTTypedObject(b []byte) (uint64, []crdtTypedDictEntry) {
	var typeIdx uint64
	var entries []crdtTypedDictEntry
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return typeIdx, entries
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			v, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return typeIdx, entries
			}
			b = b[vn:]
			typeIdx = v
		case num == 3 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return typeIdx, entries
			}
			b = b[bn:]
			var entry crdtTypedDictEntry
			tmp := val
			for len(tmp) > 0 {
				fn, ft, fnN := protowire.ConsumeTag(tmp)
				if fnN < 0 {
					break
				}
				tmp = tmp[fnN:]
				if fn == 1 && ft == protowire.VarintType {
					v, vn := protowire.ConsumeVarint(tmp)
					if vn < 0 {
						break
					}
					tmp = tmp[vn:]
					entry.keyIdx = v
				} else if fn == 2 && ft == protowire.BytesType {
					vb, vbn := protowire.ConsumeBytes(tmp)
					if vbn < 0 {
						break
					}
					tmp = tmp[vbn:]
					entry.val = parseCRDTObjectVal(vb)
				} else {
					sn := protowire.ConsumeFieldValue(fn, ft, tmp)
					if sn < 0 {
						break
					}
					tmp = tmp[sn:]
				}
			}
			entries = append(entries, entry)
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return typeIdx, entries
			}
			b = b[sn:]
		}
	}
	return typeIdx, entries
}

func parseCRDTDictionaryObj(b []byte) ([]crdtDictEntry, error) {
	f6, ok := extractSubMessageField(b, 6)
	if !ok {
		return nil, fmt.Errorf("missing f6 dictionary field")
	}
	return parseCRDTDictionaryBody(f6)
}

func parseCRDTDictionaryBody(b []byte) ([]crdtDictEntry, error) {
	var out []crdtDictEntry
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return out, fmt.Errorf("invalid Dictionary tag")
		}
		b = b[n:]
		if num == 1 && typ == protowire.BytesType {
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return out, fmt.Errorf("invalid Dictionary element")
			}
			b = b[bn:]
			var e crdtDictEntry
			tmp := val
			for len(tmp) > 0 {
				fn, ft, fnN := protowire.ConsumeTag(tmp)
				if fnN < 0 {
					break
				}
				tmp = tmp[fnN:]
				if (fn == 1 || fn == 2) && ft == protowire.BytesType {
					vb, vbn := protowire.ConsumeBytes(tmp)
					if vbn < 0 {
						break
					}
					tmp = tmp[vbn:]
					if fn == 1 {
						e.key = parseCRDTObjectVal(vb)
					} else {
						e.val = parseCRDTObjectVal(vb)
					}
				} else {
					sn := protowire.ConsumeFieldValue(fn, ft, tmp)
					if sn < 0 {
						break
					}
					tmp = tmp[sn:]
				}
			}
			out = append(out, e)
		} else {
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return out, fmt.Errorf("invalid Dictionary field %d", num)
			}
			b = b[sn:]
		}
	}
	return out, nil
}

func parseCRDTObjectVal(b []byte) crdtObjectVal {
	var v crdtObjectVal
	for len(b) > 0 {
		num, typ, n := protowire.ConsumeTag(b)
		if n < 0 {
			return v
		}
		b = b[n:]
		switch {
		case num == 1 && typ == protowire.VarintType:
			x, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return v
			}
			b = b[vn:]
			v.hasInt64 = true
			v.int64Val = int64(x)
		case num == 2 && typ == protowire.VarintType:
			x, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return v
			}
			b = b[vn:]
			v.hasUint64 = true
			v.uint64Val = x
		case num == 3 && typ == protowire.Fixed64Type:
			x, vn := protowire.ConsumeFixed64(b)
			if vn < 0 {
				return v
			}
			b = b[vn:]
			v.hasDouble = true
			v.doubleVal = float64(x)
		case num == 4 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return v
			}
			b = b[bn:]
			if utf8.Valid(val) {
				v.hasStr = true
				v.strVal = string(val)
			}
		case num == 5 && typ == protowire.BytesType:
			val, bn := protowire.ConsumeBytes(b)
			if bn < 0 {
				return v
			}
			b = b[bn:]
			v.hasBytes = true
			v.bytesVal = append([]byte(nil), val...)
		case num == 6 && typ == protowire.VarintType:
			x, vn := protowire.ConsumeVarint(b)
			if vn < 0 {
				return v
			}
			b = b[vn:]
			v.hasObjIdx = true
			v.objIdx = x
		default:
			sn := protowire.ConsumeFieldValue(num, typ, b)
			if sn < 0 {
				return v
			}
			b = b[sn:]
		}
	}
	return v
}

// ---------------------------------------------------------------------------
// Wire-level Protobuf Encoding Helpers for VersionedDocument & ICTable
// ---------------------------------------------------------------------------

func marshalCRDTObjRefIdx(idx uint64) []byte {
	var b []byte
	b = protowire.AppendTag(b, 6, protowire.VarintType)
	b = protowire.AppendVarint(b, idx)
	return b
}

func marshalCRDTObjValUint(val uint64) []byte {
	var b []byte
	b = protowire.AppendTag(b, 2, protowire.VarintType)
	b = protowire.AppendVarint(b, val)
	return b
}

func marshalCRDTNSUUIDObj(typeIdx uint64, keyUUIDIndex uint64, uuidTableIdx uint64) []byte {
	var entry []byte
	entry = protowire.AppendTag(entry, 1, protowire.VarintType)
	entry = protowire.AppendVarint(entry, keyUUIDIndex)
	entry = protowire.AppendTag(entry, 2, protowire.BytesType)
	entry = protowire.AppendBytes(entry, marshalCRDTObjValUint(uuidTableIdx))

	var custom []byte
	custom = protowire.AppendTag(custom, 1, protowire.VarintType)
	custom = protowire.AppendVarint(custom, typeIdx)
	custom = protowire.AppendTag(custom, 3, protowire.BytesType)
	custom = protowire.AppendBytes(custom, entry)

	var obj []byte
	obj = protowire.AppendTag(obj, 13, protowire.BytesType)
	obj = protowire.AppendBytes(obj, custom)
	return obj
}

func marshalCRDTTypedStrObj(typeIdx uint64, keyIdx uint64, valStr string) []byte {
	var strVal []byte
	strVal = protowire.AppendTag(strVal, 4, protowire.BytesType)
	strVal = protowire.AppendString(strVal, valStr)

	var entry []byte
	entry = protowire.AppendTag(entry, 1, protowire.VarintType)
	entry = protowire.AppendVarint(entry, keyIdx)
	entry = protowire.AppendTag(entry, 2, protowire.BytesType)
	entry = protowire.AppendBytes(entry, strVal)

	var custom []byte
	custom = protowire.AppendTag(custom, 1, protowire.VarintType)
	custom = protowire.AppendVarint(custom, typeIdx)
	custom = protowire.AppendTag(custom, 3, protowire.BytesType)
	custom = protowire.AppendBytes(custom, entry)

	var obj []byte
	obj = protowire.AppendTag(obj, 13, protowire.BytesType)
	obj = protowire.AppendBytes(obj, custom)
	return obj
}

func marshalCRDTRegisterLatestObj(targetObjIdx uint64) []byte {
	var clk []byte
	clk = protowire.AppendTag(clk, 1, protowire.BytesType)
	clk = protowire.AppendBytes(clk, marshalTopoID(crdtTopoID{replicaIdx: 0, clock: 1}))

	var reg []byte
	reg = protowire.AppendTag(reg, 1, protowire.BytesType)
	reg = protowire.AppendBytes(reg, clk)
	reg = protowire.AppendTag(reg, 2, protowire.BytesType)
	reg = protowire.AppendBytes(reg, marshalCRDTObjRefIdx(targetObjIdx))

	var obj []byte
	obj = protowire.AppendTag(obj, 1, protowire.BytesType)
	obj = protowire.AppendBytes(obj, reg)
	return obj
}

func marshalCRDTDictionaryObj(entries []crdtDictEntry) []byte {
	var obj []byte
	obj = protowire.AppendTag(obj, 6, protowire.BytesType)
	obj = protowire.AppendBytes(obj, marshalCRDTDictionaryBody(entries))
	return obj
}

func marshalCRDTDictionaryBody(entries []crdtDictEntry) []byte {
	var ts []byte
	ts = protowire.AppendTag(ts, 1, protowire.BytesType)
	ts = protowire.AppendBytes(ts, marshalTopoID(crdtTopoID{replicaIdx: 0, clock: 1}))

	var body []byte
	for _, e := range entries {
		var el []byte
		el = protowire.AppendTag(el, 1, protowire.BytesType)
		el = protowire.AppendBytes(el, marshalCRDTObjRefIdx(e.key.objIdx))
		el = protowire.AppendTag(el, 2, protowire.BytesType)
		el = protowire.AppendBytes(el, marshalCRDTObjRefIdx(e.val.objIdx))
		el = protowire.AppendTag(el, 3, protowire.BytesType)
		el = protowire.AppendBytes(el, ts)

		body = protowire.AppendTag(body, 1, protowire.BytesType)
		body = protowire.AppendBytes(body, el)
	}
	return body
}

func marshalCRDTOrderedSetObj(
	atts []crdtOrderedSetAttachment,
	dictEntries []crdtDictEntry,
	selfRepIdx uint64,
) []byte {
	n := len(atts)
	placeholderStr := strings.Repeat("\ufffc", n)

	var subs []crdtSubstring
	if n == 0 {
		subs = []crdtSubstring{
			{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
			{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
		}
	} else {
		subs = []crdtSubstring{
			{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
			{charID: crdtTopoID{selfRepIdx, 0}, length: n, timestamp: crdtTopoID{selfRepIdx, 1}, children: []int{2}},
			{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
		}
	}

	var ms []byte
	ms = protowire.AppendTag(ms, 2, protowire.BytesType)
	ms = protowire.AppendString(ms, placeholderStr)
	for _, s := range subs {
		ms = protowire.AppendTag(ms, 3, protowire.BytesType)
		ms = protowire.AppendBytes(ms, marshalSingleSubstring(s))
	}
	for i := 0; i < n; i++ {
		var run []byte
		run = protowire.AppendTag(run, 1, protowire.VarintType)
		run = protowire.AppendVarint(run, 1)
		ms = protowire.AppendTag(ms, 5, protowire.BytesType)
		ms = protowire.AppendBytes(ms, run)
	}

	var f1Content []byte
	f1Content = protowire.AppendTag(f1Content, 1, protowire.BytesType)
	f1Content = protowire.AppendBytes(f1Content, ms)
	for _, a := range atts {
		var ab []byte
		ab = protowire.AppendTag(ab, 1, protowire.VarintType)
		ab = protowire.AppendVarint(ab, a.index)
		ab = protowire.AppendTag(ab, 2, protowire.BytesType)
		ab = protowire.AppendBytes(ab, a.uuid)
		f1Content = protowire.AppendTag(f1Content, 2, protowire.BytesType)
		f1Content = protowire.AppendBytes(f1Content, ab)
	}

	selfEntries := make([]crdtDictEntry, len(dictEntries))
	for i, e := range dictEntries {
		selfEntries[i] = crdtDictEntry{key: e.key, val: e.key}
	}

	var outerF1 []byte
	outerF1 = protowire.AppendTag(outerF1, 1, protowire.BytesType)
	outerF1 = protowire.AppendBytes(outerF1, f1Content)
	outerF1 = protowire.AppendTag(outerF1, 2, protowire.BytesType)
	outerF1 = protowire.AppendBytes(outerF1, marshalCRDTDictionaryBody(dictEntries))

	var f16 []byte
	f16 = protowire.AppendTag(f16, 1, protowire.BytesType)
	f16 = protowire.AppendBytes(f16, outerF1)
	f16 = protowire.AppendTag(f16, 2, protowire.BytesType)
	f16 = protowire.AppendBytes(f16, marshalCRDTDictionaryBody(selfEntries))

	var obj []byte
	obj = protowire.AppendTag(obj, 16, protowire.BytesType)
	obj = protowire.AppendBytes(obj, f16)
	return obj
}

func marshalTableCellObject(cell NoteTableCellModel, selfRepIdx uint64) []byte {
	norm := normalizeCellModel(cell)
	nowSec := uint64(time.Now().UnixMilli() / 1000)

	var textBuf strings.Builder
	var runs [][]byte
	for pIdx, p := range norm.Paragraphs {
		paraUUID := makeRandomUUIDBytes()
		paraU16 := 0
		for _, sp := range p.Spans {
			clean := strings.ReplaceAll(sp.Text, "\n", "\u2028")
			u16 := len(utf16.Encode([]rune(clean)))
			if u16 <= 0 {
				continue
			}
			textBuf.WriteString(clean)
			runs = append(runs, marshalSingleAttributeRun(u16, p, sp, string(paraUUID), nowSec))
			paraU16 += u16
		}
		if pIdx < len(norm.Paragraphs)-1 {
			textBuf.WriteByte('\n')
			runs = append(runs, marshalSingleAttributeRun(1, p, NoteSpan{}, string(paraUUID), nowSec))
		} else if paraU16 == 0 && len(norm.Paragraphs) > 1 {
			// Empty trailing line in a multi-line cell doesn't need extra chars.
		}
	}

	fullText := textBuf.String()
	u16Len := len(utf16.Encode([]rune(fullText)))

	var subs []crdtSubstring
	if u16Len == 0 {
		subs = []crdtSubstring{
			{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
			{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
		}
	} else {
		subs = []crdtSubstring{
			{charID: crdtTopoID{0, 0}, length: 0, timestamp: crdtTopoID{0, 0}, children: []int{1}},
			{charID: crdtTopoID{selfRepIdx, 0}, length: u16Len, timestamp: crdtTopoID{selfRepIdx, 1}, children: []int{2}},
			{charID: crdtTopoID{0, -1}, length: 0, timestamp: crdtTopoID{0, -1}},
		}
	}

	var ms []byte
	ms = protowire.AppendTag(ms, 2, protowire.BytesType)
	ms = protowire.AppendString(ms, fullText)
	for _, s := range subs {
		ms = protowire.AppendTag(ms, 3, protowire.BytesType)
		ms = protowire.AppendBytes(ms, marshalSingleSubstring(s))
	}
	for _, r := range runs {
		ms = protowire.AppendTag(ms, 5, protowire.BytesType)
		ms = protowire.AppendBytes(ms, r)
	}

	var obj []byte
	obj = protowire.AppendTag(obj, 10, protowire.BytesType)
	obj = protowire.AppendBytes(obj, ms)
	return obj
}

func marshalSingleSubstring(s crdtSubstring) []byte {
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
	return subB
}

func marshalICTableRootObj(
	typeIdx uint64,
	keyIdentity uint64,
	keyCellCols, cellColsObjIdx uint64,
	keyCrRows, crRowsObjIdx uint64,
	keyCrCols, crColsObjIdx uint64,
	keyColDir, dirRegObjIdx uint64,
) []byte {
	var idVal []byte
	idVal = protowire.AppendTag(idVal, 4, protowire.BytesType)
	idVal = protowire.AppendString(idVal, "00000000-0000-0000-0000-000000000000")

	var eID []byte
	eID = protowire.AppendTag(eID, 1, protowire.VarintType)
	eID = protowire.AppendVarint(eID, keyIdentity)
	eID = protowire.AppendTag(eID, 2, protowire.BytesType)
	eID = protowire.AppendBytes(eID, idVal)

	appendRefEntry := func(custom *[]byte, kIdx uint64, targetObj uint64) {
		var e []byte
		e = protowire.AppendTag(e, 1, protowire.VarintType)
		e = protowire.AppendVarint(e, kIdx)
		e = protowire.AppendTag(e, 2, protowire.BytesType)
		e = protowire.AppendBytes(e, marshalCRDTObjRefIdx(targetObj))
		*custom = protowire.AppendTag(*custom, 3, protowire.BytesType)
		*custom = protowire.AppendBytes(*custom, e)
	}

	var custom []byte
	custom = protowire.AppendTag(custom, 1, protowire.VarintType)
	custom = protowire.AppendVarint(custom, typeIdx)
	custom = protowire.AppendTag(custom, 3, protowire.BytesType)
	custom = protowire.AppendBytes(custom, eID)
	appendRefEntry(&custom, keyCellCols, cellColsObjIdx)
	appendRefEntry(&custom, keyCrRows, crRowsObjIdx)
	appendRefEntry(&custom, keyCrCols, crColsObjIdx)
	appendRefEntry(&custom, keyColDir, dirRegObjIdx)

	var obj []byte
	obj = protowire.AppendTag(obj, 13, protowire.BytesType)
	obj = protowire.AppendBytes(obj, custom)
	return obj
}

func marshalCRDTDocumentProto(
	headerClocks []crdtHeaderClock,
	objects [][]byte,
	keys []string,
	types []string,
	uuids [][]byte,
	timestamps []crdtClockEntry,
) []byte {
	var doc []byte

	var hcMsg []byte
	for _, hc := range headerClocks {
		var entry []byte
		entry = protowire.AppendTag(entry, 1, protowire.VarintType)
		entry = protowire.AppendVarint(entry, hc.idx)
		entry = protowire.AppendTag(entry, 2, protowire.VarintType)
		entry = protowire.AppendVarint(entry, hc.clock)
		hcMsg = protowire.AppendTag(hcMsg, 1, protowire.BytesType)
		hcMsg = protowire.AppendBytes(hcMsg, entry)
	}
	doc = protowire.AppendTag(doc, 1, protowire.BytesType)
	doc = protowire.AppendBytes(doc, hcMsg)

	doc = protowire.AppendTag(doc, 2, protowire.BytesType)
	doc = protowire.AppendBytes(doc, nil)

	for _, o := range objects {
		doc = protowire.AppendTag(doc, 3, protowire.BytesType)
		doc = protowire.AppendBytes(doc, o)
	}
	for _, k := range keys {
		doc = protowire.AppendTag(doc, 4, protowire.BytesType)
		doc = protowire.AppendString(doc, k)
	}
	for _, t := range types {
		doc = protowire.AppendTag(doc, 5, protowire.BytesType)
		doc = protowire.AppendString(doc, t)
	}
	for _, u := range uuids {
		doc = protowire.AppendTag(doc, 6, protowire.BytesType)
		doc = protowire.AppendBytes(doc, u)
	}

	var vt []byte
	for _, clk := range timestamps {
		var entry []byte
		entry = protowire.AppendTag(entry, 1, protowire.BytesType)
		entry = protowire.AppendBytes(entry, clk.uuid)
		entry = protowire.AppendTag(entry, 2, protowire.BytesType)
		entry = protowire.AppendBytes(entry, marshalCRDTClockVal(clk.charC))
		entry = protowire.AppendTag(entry, 2, protowire.BytesType)
		entry = protowire.AppendBytes(entry, marshalCRDTClockVal(clk.attrC))
		vt = protowire.AppendTag(vt, 1, protowire.BytesType)
		vt = protowire.AppendBytes(vt, entry)
	}
	doc = protowire.AppendTag(doc, 7, protowire.BytesType)
	doc = protowire.AppendBytes(doc, vt)

	return doc
}

func marshalCRDTClockVal(v uint64) []byte {
	var b []byte
	b = protowire.AppendTag(b, 1, protowire.VarintType)
	b = protowire.AppendVarint(b, v)
	return b
}

func isValidUUID32(s string) bool {
	if len(s) != 32 {
		return false
	}
	_, err := hex.DecodeString(s)
	return err == nil
}
