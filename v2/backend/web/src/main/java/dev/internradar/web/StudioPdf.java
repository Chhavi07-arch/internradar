package dev.internradar.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

/** Plain, selectable text with an embedded font. Never silently substitutes missing glyphs. */
final class StudioPdf {
    private static final float MARGIN = 48;
    private static final float SIZE = 11;
    private static final float LEADING = 16;
    private static final PDRectangle PAPER = PDRectangle.A4;
    private static final float WIDTH = (PAPER.getWidth() - 2 * MARGIN) * 1000 / SIZE;
    private static final int ROWS = 1 + (int) ((PAPER.getHeight() - 2 * MARGIN) / LEADING);

    private StudioPdf() {}

    static byte[] render(List<String> lines) {
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream();
                var fontData = StudioPdf.class.getResourceAsStream("studio/DejaVuSans.ttf")) {
            if (fontData == null) throw new IllegalStateException("Missing bundled Studio font");
            var font = PDType0Font.load(doc, fontData);
            var rows = wrap(lines, font);
            for (int offset = 0; offset < rows.size(); offset += ROWS) {
                var page = new PDPage(PAPER);
                doc.addPage(page);
                try (var stream = new PDPageContentStream(doc, page)) {
                    stream.beginText();
                    stream.setFont(font, SIZE);
                    stream.setLeading(LEADING);
                    stream.newLineAtOffset(MARGIN, PAPER.getHeight() - MARGIN);
                    for (int i = offset; i < Math.min(rows.size(), offset + ROWS); i++) {
                        if (i > offset) stream.newLine();
                        stream.showText(rows.get(i));
                    }
                    stream.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Could not render Studio PDF", e);
        }
    }

    private static List<String> wrap(List<String> lines, PDType0Font font) throws IOException {
        var rows = new java.util.ArrayList<String>();
        var widths = new HashMap<Integer, Float>();
        for (String line : lines) {
            if (line.isEmpty()) rows.add("");
            for (int start = 0; start < line.length();) {
                int end = start;
                int breakAt = start;
                float width = 0;
                while (end < line.length()) {
                    int cp = line.codePointAt(end);
                    Float glyphWidth = widths.get(cp);
                    if (glyphWidth == null) {
                        try {
                            glyphWidth = font.getStringWidth(Character.toString(cp));
                        } catch (IllegalArgumentException noGlyph) {
                            throw ResumeDrafts.invalid("The PDF font cannot render character U+%04X; edit the line and review it again".formatted(cp));
                        }
                        widths.put(cp, glyphWidth);
                    }
                    if (width + glyphWidth > WIDTH && end > start) break;
                    width += glyphWidth;
                    end += Character.charCount(cp);
                    if (cp == ' ') breakAt = end;
                }
                int next = end < line.length() && breakAt > start ? breakAt : end;
                rows.add(line.substring(start, next)); // Preserve all reviewed characters, even at a visual wrap.
                start = next;
            }
        }
        return rows;
    }
}
