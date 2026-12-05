package icloudcore

import (
	"testing"
)

// Real gzipped ICTable payload captured from CloudKit Attachment `98440632-3349-4D53-B8F9-32F21AA66EB7`
// ("表格 1" / "表格 2" / "表格 3" / "表格 4").
const capturedTestTable2x2Base64 = "H4sIAAAAAAAAE+NgEDolyMEgwCB1WJCLjYsFyGQUYpAKyPLjEJDS4mAQUlNSMYACXSwEDEixcTAKMRkwAmlmIM0DpFmAND+QZgXSQlJqRipcAlxMBuxAHpMU1CawCDdQhAMmAlcH0s2Moo4NKMIKVzeLMWg6oxDHi4Urni3Yo2AsJQAWB3kETGswgkUYgSIsUiCaUYNJSoyLAyj3Hwj4gergbC1TDiYhEQlGL4FjtZr5ZUneB1vC7pnuDgstkZLmktQLyMxLd0vMSw/1DEmtKAl21g1KTS/NSSzSksCpjSeLiwPoSaA8E4ZTDQevU5lQeMwoccGJERdcOOLChDoe/LU9bs2DzZ5z1wb/zTn9PXo/kR7E0IbqOKPB5Tjk8GaROs/YxHiakWsRI1cVl48Q2/v9e4AIj4OZwA5mwONgJg5GEBYSAeZkgZ1zNrd77/JaPs3C9HSMLe8NoCijkEDTKbO4Rx6uHJteeM+XWvrghRAkznmBMcyCEud8QBE2mAiSKl4MVXzwlIHsP1YUHhutfbslY8OisGn+0muvKD16ZR9QC/Ft9f35PslZzqtbj99Z9GlS7wmoPwSAruZG8YcgUIQdzbcgVQIYqgSx+pYdhcchxcPFBTWLyUBYSjdLm4NRSp2DTUhZSdE5KCQxKSfVOT+nNDfPJbMoNbkkMz/PJzWtJCQ/KDM9o0SJIzMlNa8ks6RSiTs5NScHorJYiTM01NPFMy8ltUKJLbkoKL8cKJRcBJMVSy7CZq4SS3FqTpqWeHJ+rl5iQUFOqp5zkEuInl+wX2luUmoRFongkiJgytYSxZAAWa8lhiYM9E0pkKOlgSEOzA6ZxSWpRb6lOSWZYYk5pak+qYnFJVrKRKjEsB1oTVFqqpYkVmG//BRMHX7BLoklidiFU7UMEcJ5+SWpxXqezs45+aUpwZV5yUDf+ydlAYPPERiCZcBocC0DRgeyD2Fa3ID+AekITs2BhHZwCchwJUyVISGOpSmZ+UGpyflFKaDg1SasRs+tKDE9F2S1KjbFIUWJecXJRZkFJcGpEGXi6MqgSQ1TAqgfJGEkMN3a4ZmzmJ/LnF6W6sMvd9caCchkXdZ4L+3Jtf3NqyWvvCJVjQT+3zXh/LfFP3u6eu3NmfvqbhsJnMxbdDj2lUv9YrmKHZ/6/t8wErikdNzWn81lye7L7CrzH2lHGGEUNEYYBZIRRvY0wsjGVjJcUlwYrhRiAjU3OJgAqWT07c8IAAA="

func TestDecodeCapturedICTable2x2(t *testing.T) {
	tbl, err := DecodeTableMergeableData(capturedTestTable2x2Base64)
	if err != nil {
		t.Fatalf("DecodeTableMergeableData failed: %v", err)
	}
	if len(tbl.Rows) != 2 || len(tbl.Rows[0]) != 2 || len(tbl.Rows[1]) != 2 {
		t.Fatalf("expected 2x2 table, got %dx%d", len(tbl.Rows), len(tbl.Rows[0]))
	}
	want := [][]string{
		{"表格 1", "表格 2"},
		{"表格 3", "表格 4"},
	}
	for r := 0; r < 2; r++ {
		for c := 0; c < 2; c++ {
			if got := tbl.Rows[r][c].PlainText; got != want[r][c] {
				t.Fatalf("cell(%d,%d) = %q, want %q", r, c, got, want[r][c])
			}
		}
	}
	summary, preview := BuildTableSummary(tbl)
	wantSummary := "表格 1\n表格 2\n表格 3\n表格 4\n"
	if summary != wantSummary {
		t.Fatalf("summary = %q, want %q", summary, wantSummary)
	}
	if len(preview) != 2 || preview[0] != "表格 1 | 表格 2" || preview[1] != "表格 3 | 表格 4" {
		t.Fatalf("unexpected preview lines: %+v", preview)
	}
}

func TestUpdateTableMergeableDataRoundTripAndPreservesUUIDs(t *testing.T) {
	orig, err := DecodeTableMergeableData(capturedTestTable2x2Base64)
	if err != nil {
		t.Fatalf("decode failed: %v", err)
	}
	edited := &NoteTableModel{
		RowUuids:      orig.RowUuids,
		ColUuids:      append(append([]string(nil), orig.ColUuids...), ""),
		IsRightToLeft: false,
		Rows: [][]NoteTableCellModel{
			{
				{PlainText: "项目"},
				{PlainText: "数量"},
				{PlainText: "备注"},
			},
			{
				{PlainText: "苹果"},
				{PlainText: "3"},
				{Paragraphs: []NoteParagraph{{StyleType: NoteStyleBody, Spans: []NoteSpan{{Text: "加粗", Bold: true}}}}},
			},
			{
				{PlainText: "香蕉"},
				{PlainText: "5"},
				{PlainText: ""},
			},
		},
	}

	b64, summary, _, err := UpdateTableMergeableData(capturedTestTable2x2Base64, "11223344556677889900aabbccddeeff", edited)
	if err != nil {
		t.Fatalf("UpdateTableMergeableData failed: %v", err)
	}
	if summary == "" {
		t.Fatalf("expected non-empty summary")
	}

	redecoded, err := DecodeTableMergeableData(b64)
	if err != nil {
		t.Fatalf("redecode failed: %v", err)
	}
	if len(redecoded.Rows) != 3 || len(redecoded.Rows[0]) != 3 {
		t.Fatalf("expected 3x3 table, got %dx%d", len(redecoded.Rows), len(redecoded.Rows[0]))
	}
	if redecoded.RowUuids[0] != orig.RowUuids[0] || redecoded.ColUuids[0] != orig.ColUuids[0] {
		t.Fatalf("expected existing row/col UUIDs preserved")
	}
	if redecoded.Rows[1][2].PlainText != "加粗" || !redecoded.Rows[1][2].Paragraphs[0].Spans[0].Bold {
		t.Fatalf("expected cell rich bold formatting preserved, got %+v", redecoded.Rows[1][2])
	}
}
