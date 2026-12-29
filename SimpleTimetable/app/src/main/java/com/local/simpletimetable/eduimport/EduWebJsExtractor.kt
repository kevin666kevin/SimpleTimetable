package com.local.simpletimetable.eduimport

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ExtractedTableCell(
    val dayOfWeek: Int,       // 1..7
    val rowIndex: Int,        // 0-based body row index
    val rowHeader: String = "",
    val rowSpan: Int = 1,
    val text: String,
)

@Serializable
data class ExtractedTable(
    val totalBodyRows: Int = 0,
    val cells: List<ExtractedTableCell> = emptyList(),
)

@Serializable
data class WebExtractionPayload(
    val url: String = "",
    val title: String = "",
    val cards: List<String> = emptyList(),
    val tables: List<ExtractedTable> = emptyList(),
    val fullText: String = "",
)

object EduWebJsExtractor {

    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Read-only JavaScript snippet executed on demand inside the WebView.
     * Collects course cards, standard timetable tables, and visible text across
     * the main document and any accessible same-origin iframes.
     */
    val EXTRACT_SCRIPT: String = """
        (function() {
            function collectDocs(win, out) {
                try {
                    if (!win || !win.document) return;
                    out.push(win.document);
                    var frames = win.document.querySelectorAll('iframe, frame');
                    for (var i = 0; i < frames.length; i++) {
                        try {
                            if (frames[i].contentWindow) {
                                collectDocs(frames[i].contentWindow, out);
                            }
                        } catch (e) {}
                    }
                } catch (e) {}
            }

            var docs = [];
            collectDocs(window, docs);

            var timeRe = /(?:\d[\d,\-~]*\s*(?:[单双]\s*周|周\s*[(（]?[单双]?周?[)）]?)\s*(?:>>|>|\s)+.*?(?:星期|周)[一二三四五六日天七1-7])|(?:(?:星期|周)[一二三四五六日天七1-7].*?\d{1,2}\s*[-~—–]?\s*\d{0,2}\s*节)/;
            var codeRe = /\b[A-Za-z]{1,6}\d{4,}(?:[_-]\d{1,4})?\b/g;

            function getText(el) {
                return ((el && (el.innerText || el.textContent)) || '').trim();
            }

            // 1. Extract individual course cards (ideal for mobile "选课结果" card lists)
            var cardNodes = [];
            for (var d = 0; d < docs.length; d++) {
                var doc = docs[d];
                var all = doc.querySelectorAll('div, li, section, article, .card, .van-card, .el-card');
                for (var i = 0; i < all.length; i++) {
                    var el = all[i];
                    var txt = getText(el);
                    if (txt.length < 18 || txt.length > 900) continue;
                    if (!timeRe.test(txt)) continue;
                    var codes = txt.match(codeRe);
                    // A single course card contains at most 1 course code (or 0 if card omits codes)
                    if (codes && codes.length > 1) continue;
                    cardNodes.push({ el: el, txt: txt, hasCode: !!(codes && codes.length === 1) });
                }
            }

            // Prefer smallest enclosing card node that holds a full card (or the single course code).
            // Remove ancestor containers that strictly wrap another matched card node,
            // EXCEPT keep the slightly bigger card if inner node lacked the course code/name while outer has 1 code.
            var filteredCards = [];
            for (var i = 0; i < cardNodes.length; i++) {
                var cur = cardNodes[i];
                var skip = false;
                for (var j = 0; j < cardNodes.length; j++) {
                    if (i === j) continue;
                    var other = cardNodes[j];
                    if (cur.el.contains(other.el)) {
                        // cur is ancestor of other: skip cur if other already has >= info (or same code status)
                        if (other.hasCode || !cur.hasCode) {
                            // Keep outer only if inner has < 3 lines (meaning inner is just the time sub-div)
                            var otherLines = other.txt.split(/\r?\n/).filter(function(s){ return s.trim().length > 0; }).length;
                            if (otherLines >= 4) {
                                skip = true;
                                break;
                            }
                        }
                    } else if (other.el.contains(cur.el)) {
                        // other is ancestor of cur: skip cur if cur is only a tiny time sub-div (<4 lines) and outer has <=1 code
                        var curLines = cur.txt.split(/\r?\n/).filter(function(s){ return s.trim().length > 0; }).length;
                        if (curLines < 4 || (!cur.hasCode && other.hasCode)) {
                            skip = true;
                            break;
                        }
                    }
                }
                if (!skip) filteredCards.push(cur.txt);
            }

            // Deduplicate identical card text preserving order
            var uniqueCards = [];
            var seenCard = {};
            for (var i = 0; i < filteredCards.length; i++) {
                var k = filteredCards[i].replace(/\s+/g, ' ');
                if (!seenCard[k]) {
                    seenCard[k] = true;
                    uniqueCards.push(filteredCards[i]);
                }
            }

            // 2. Extract standard weekly timetable <table> grids
            function parseDayHeader(str) {
                var s = (str || '').replace(/\s+/g, '');
                if (/星期一|周一|Mon/i.test(s)) return 1;
                if (/星期二|周二|Tue/i.test(s)) return 2;
                if (/星期三|周三|Wed/i.test(s)) return 3;
                if (/星期四|周四|Thu/i.test(s)) return 4;
                if (/星期五|周五|Fri/i.test(s)) return 5;
                if (/星期六|周六|Sat/i.test(s)) return 6;
                if (/星期日|星期天|周日|周天|Sun/i.test(s)) return 7;
                return 0;
            }

            var extractedTables = [];
            for (var d = 0; d < docs.length; d++) {
                var tables = docs[d].querySelectorAll('table');
                for (var t = 0; t < tables.length; t++) {
                    var tbl = tables[t];
                    var rows = tbl.rows;
                    if (!rows || rows.length < 3) continue;

                    // Locate weekday header row
                    var headerRowIdx = -1;
                    var colToDay = {};
                    for (var r = 0; r < Math.min(3, rows.length); r++) {
                        var map = {};
                        var hit = 0;
                        var colCursor = 0;
                        var rCells = rows[r].cells;
                        for (var c = 0; c < rCells.length; c++) {
                            var span = rCells[c].colSpan || 1;
                            var day = parseDayHeader(getText(rCells[c]));
                            if (day > 0) {
                                map[colCursor] = day;
                                hit++;
                            }
                            colCursor += span;
                        }
                        if (hit >= 5) {
                            headerRowIdx = r;
                            colToDay = map;
                            break;
                        }
                    }
                    if (headerRowIdx < 0) continue;

                    // Expand table matrix handling rowSpan / colSpan
                    var occupied = [];
                    var bodyCells = [];
                    var bodyRowCount = rows.length - headerRowIdx - 1;

                    for (var r = headerRowIdx + 1; r < rows.length; r++) {
                        var bIdx = r - headerRowIdx - 1;
                        if (!occupied[bIdx]) occupied[bIdx] = {};
                        var rCells = rows[r].cells;
                        var colCursor = 0;
                        var rowHeaderText = '';

                        for (var c = 0; c < rCells.length; c++) {
                            while (occupied[bIdx][colCursor]) colCursor++;
                            var cell = rCells[c];
                            var rSpan = cell.rowSpan || 1;
                            var cSpan = cell.colSpan || 1;
                            var cellTxt = getText(cell);

                            for (var dr = 0; dr < rSpan; dr++) {
                                if (!occupied[bIdx + dr]) occupied[bIdx + dr] = {};
                                for (var dc = 0; dc < cSpan; dc++) {
                                    occupied[bIdx + dr][colCursor + dc] = true;
                                }
                            }

                            var day = colToDay[colCursor] || 0;
                            if (day === 0 && cellTxt.length > 0 && cellTxt.length <= 24) {
                                rowHeaderText = rowHeaderText ? (rowHeaderText + ' ' + cellTxt) : cellTxt;
                            } else if (day > 0 && cellTxt.length >= 2) {
                                bodyCells.push({
                                    dayOfWeek: day,
                                    rowIndex: bIdx,
                                    rowHeader: rowHeaderText,
                                    rowSpan: rSpan,
                                    text: cellTxt
                                });
                            }
                            colCursor += cSpan;
                        }
                    }

                    if (bodyCells.length > 0) {
                        extractedTables.push({
                            totalBodyRows: bodyRowCount,
                            cells: bodyCells
                        });
                    }
                }
            }

            // 3. Collect full visible text fallback
            var fullParts = [];
            for (var d = 0; d < docs.length; d++) {
                var bodyTxt = getText(docs[d].body);
                if (bodyTxt) fullParts.push(bodyTxt);
            }

            return JSON.stringify({
                url: window.location.href || '',
                title: document.title || '',
                cards: uniqueCards,
                tables: extractedTables,
                fullText: fullParts.join('\n\n')
            });
        })();
    """.trimIndent()

    fun decodeJsResult(rawJsReturn: String?): WebExtractionPayload? {
        if (rawJsReturn.isNullOrBlank() || rawJsReturn == "null") return null
        return runCatching {
            val unwrapped = if (rawJsReturn.startsWith("\"") && rawJsReturn.endsWith("\"")) {
                json.decodeFromString<String>(rawJsReturn)
            } else {
                rawJsReturn
            }
            json.decodeFromString<WebExtractionPayload>(unwrapped)
        }.getOrNull()
    }
}
