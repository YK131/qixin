package cn.qixin.sync;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

final class AiAttachment {
    static final int MAX_FILES = 3;
    static final int MAX_BYTES = 4 * 1024 * 1024;
    static final int MAX_BATCH_BYTES = 8 * 1024 * 1024;
    private static final int MAX_TEXT = 100_000;
    private static final String WORD = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    final String name;
    final int size;
    private final String mime;
    private final String content;

    private AiAttachment(String name, int size, String mime, String content) {
        this.name = name;
        this.size = size;
        this.mime = mime;
        this.content = content;
    }

    static final class Source {
        final String name;
        final String mime;
        final byte[] bytes;

        Source(String name, String mime, byte[] bytes) {
            this.name = name;
            this.mime = mime;
            this.bytes = bytes;
        }

        AiAttachment decode() throws Exception { return AiAttachment.decode(name, mime, bytes); }
    }

    static AiAttachment from(ContentResolver resolver, Uri uri, int remaining) throws Exception {
        return readSource(resolver, uri, remaining).decode();
    }

    static Source readSource(ContentResolver resolver, Uri uri, int remaining) throws Exception {
        if (!"content".equals(uri.getScheme())) throw new IOException("请从系统文件选择器选择附件");
        String name = "附件";
        try (Cursor fields = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE},
                null, null, null)) {
            if (fields != null && fields.moveToFirst()) {
                int title = fields.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                int size = fields.getColumnIndex(OpenableColumns.SIZE);
                if (title >= 0 && fields.getString(title) != null) name = fields.getString(title);
                if (size >= 0 && !fields.isNull(size) && fields.getLong(size) > Math.min(MAX_BYTES, remaining))
                    throw new IOException("附件太大，单个文件上限 4 MB，每条消息共 8 MB");
            }
        }
        name = name.replaceAll("[\\\\/\\p{Cntrl}]", "_").trim();
        if (name.isEmpty()) name = "附件";
        String mime = resolver.getType(uri);
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("无法打开附件");
            byte[] bytes;
            try { bytes = AiApi.readLimited(input, Math.min(MAX_BYTES, remaining)); }
            catch (IOException error) { throw new IOException("无法读取附件，或附件超过大小限制", error); }
            return new Source(name, mime, bytes);
        }
    }

    static AiAttachment decode(String name, String reported, byte[] bytes) throws Exception {
        if (bytes.length == 0) throw new IOException("附件为空");
        if (bytes.length > MAX_BYTES) throw new IOException("单个附件最多 4 MB");
        String lower = name.toLowerCase(Locale.ROOT);
        String image = imageType(bytes);
        String fileMime = reported == null ? "" : reported.toLowerCase(Locale.ROOT);
        boolean pdf = starts(bytes, "%PDF-", 0);
        if (name.length() > 180) name = name.substring(0, 176) + "…";
        if (pdf || image != null) return new AiAttachment(name, bytes.length, pdf ? "application/pdf" : image,
                Base64.getEncoder().encodeToString(bytes));

        String value;
        if (lower.endsWith(".docx") || fileMime.equals("application/vnd.openxmlformats-officedocument.wordprocessingml.document")) {
            value = docx(bytes);
        } else if (fileMime.startsWith("text/") || lower.matches(".*\\.(txt|md|csv|tsv|json|xml|yaml|yml|log|py|cpp|c|h|hpp|java|js|css|html|sql)")) {
            value = text(bytes);
        } else {
            throw new IOException("支持 PDF、JPG／PNG／WebP、Word .docx 和常见文本文件");
        }
        if (value.trim().isEmpty()) throw new IOException("附件中没有可读取的文字");
        if (value.indexOf('\0') >= 0 || value.length() > MAX_TEXT) throw new IOException("附件文字过长或不是可读取的文本");
        return new AiAttachment(name, bytes.length, "text/plain", value);
    }

    private static String text(byte[] bytes) throws IOException {
        Charset encoding = StandardCharsets.UTF_8;
        int skip = 0;
        if (starts(bytes, "\u00ef\u00bb\u00bf", 0)) skip = 3;
        else if (starts(bytes, "\u00ff\u00fe", 0)) { encoding = StandardCharsets.UTF_16LE; skip = 2; }
        else if (starts(bytes, "\u00fe\u00ff", 0)) { encoding = StandardCharsets.UTF_16BE; skip = 2; }
        try {
            return encoding.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes, skip, bytes.length - skip)).toString();
        } catch (java.nio.charset.CharacterCodingException error) {
            throw new IOException("请将文本文件保存为 UTF-8 或带编码标记的 UTF-16", error);
        }
    }

    private static boolean starts(byte[] bytes, String magic, int offset) {
        if (bytes.length < offset + magic.length()) return false;
        for (int i = 0; i < magic.length(); i++) if ((bytes[offset + i] & 255) != magic.charAt(i)) return false;
        return true;
    }

    private static String imageType(byte[] bytes) {
        if (starts(bytes, "\u00ff\u00d8\u00ff", 0)) return "image/jpeg";
        if (starts(bytes, "\u0089PNG\r\n\u001a\n", 0)) return "image/png";
        if (starts(bytes, "RIFF", 0) && starts(bytes, "WEBP", 8)) return "image/webp";
        return null;
    }

    private static String docx(byte[] bytes) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            int budget = 8 * 1024 * 1024;
            ZipEntry entry;
            for (int i = 0; i < 256 && (entry = zip.getNextEntry()) != null; i++) {
                if ("word/document.xml".equals(entry.getName())) {
                    return readWordText(AiApi.readLimited(zip, Math.min(budget, 2 * 1024 * 1024)));
                }
                byte[] scratch = new byte[8192];
                int count;
                while ((count = zip.read(scratch)) != -1) {
                    budget -= count;
                    if (budget < 0) throw new IOException("Word 文档解压后过大");
                }
            }
        }
        throw new IOException("未找到可读取的 Word 正文");
    }

    private static String readWordText(byte[] xml) throws Exception {
        XmlPullParser parser = Xml.newPullParser();
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true);
        if (parser.getFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL)) {
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false);
        }
        parser.setInput(new ByteArrayInputStream(xml), null);
        StringBuilder result = new StringBuilder();
        boolean reading = false;
        for (int event = parser.nextToken(); event != XmlPullParser.END_DOCUMENT; event = parser.nextToken()) {
            if (event == XmlPullParser.DOCDECL) throw new IOException("不支持含外部文档声明的 Word 文件");
            if (event == XmlPullParser.START_TAG && WORD.equals(parser.getNamespace())) {
                String node = parser.getName();
                if ("t".equals(node)) reading = true;
                if ("tab".equals(node)) result.append('\t');
                if ("br".equals(node)) result.append('\n');
            } else if (event == XmlPullParser.END_TAG && WORD.equals(parser.getNamespace())) {
                if ("t".equals(parser.getName())) reading = false;
                if ("p".equals(parser.getName())) result.append('\n');
            } else if (reading && (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT || event == XmlPullParser.ENTITY_REF)) {
                String chunk = parser.getText();
                if (chunk != null) result.append(chunk);
            }
            if (result.length() > MAX_TEXT) throw new IOException("Word 正文超过 10 万字符");
        }
        return result.toString();
    }

    boolean isImage() { return mime.startsWith("image/"); }

    boolean isText() { return "text/plain".equals(mime); }

    String asText() { return "附件 " + name + "\n" + content; }

    String textBody() { return isText() ? content : ""; }

    void addTo(JSONArray parts) throws Exception {
        if (isText()) {
            parts.put(new JSONObject().put("type", "text").put("text", asText()));
            return;
        }
        String dataUrl = "data:" + mime + ";base64," + content;
        if ("application/pdf".equals(mime)) {
            parts.put(new JSONObject().put("type", "file").put("file",
                    new JSONObject().put("filename", name).put("file_data", dataUrl)));
        } else {
            parts.put(new JSONObject().put("type", "image_url").put("image_url", new JSONObject().put("url", dataUrl)));
        }
    }
}
