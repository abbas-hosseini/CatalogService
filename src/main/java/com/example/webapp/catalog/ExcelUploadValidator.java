package com.example.webapp.catalog;

import org.apache.poi.poifs.filesystem.*;
import org.apache.poi.openxml4j.util.ZipSecureFile;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.web.multipart.MultipartFile;
import org.xml.sax.*;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.SAXParserFactory;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.stream.Stream;
import java.util.zip.*;

/** File-level checks shared by preview and commit, before POI reads any cell data. */
final class ExcelUploadValidator {
    static final int MAX_BYTES = 5 * 1024 * 1024;
    static final int MAX_ENTRY_BYTES = 16 * 1024 * 1024;
    static final int MAX_EXPANDED_BYTES = 32 * 1024 * 1024;
    static final int MAX_ENTRIES = 512;
    private static final String XLSX_MAIN =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml";
    private static final String ACTIVE_MESSAGE =
        "فایل دارای ماکرو، محتوای فعال، شیء تعبیه‌شده یا ارتباط خارجی است. داده‌ها را به‌صورت مقادیر ساده در قالب نمونه کپی و دوباره بارگذاری کنید.";
    private static final String INVALID_MESSAGE =
        "ساختار فایل اکسل نامعتبر یا پشتیبانی‌نشده است. یک فایل سالم و بدون رمز مطابق قالب نمونه بارگذاری کنید.";

    static {
        ZipSecureFile.setMaxEntrySize(MAX_ENTRY_BYTES);
        // Preserve POI's compression-ratio protection as a second check.
    }

    private ExcelUploadValidator() {}

    static Workbook open(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty()) throw new CatalogException(400, "فایل اکسل خالی است.");
        if (file.getSize() > MAX_BYTES) throw tooLarge();
        String filename = Objects.requireNonNullElse(file.getOriginalFilename(), "");
        if (filename.length() > 255 || !filename.equals(filename.strip()) ||
            filename.chars().anyMatch(c -> Character.isISOControl(c) || "/\\:%".indexOf(c) >= 0))
            throw new CatalogException(400, "نام فایل نامعتبر است؛ فایل را با نام ساده و پسوند xlsx یا xls بارگذاری کنید.");
        String lower = filename.toLowerCase(Locale.ROOT);
        boolean xlsx = lower.endsWith(".xlsx");
        if ((!xlsx && !lower.endsWith(".xls")) || filename.startsWith("."))
            throw new CatalogException(400, "فقط فایل اکسل xlsx یا xls بدون ماکرو مجاز است.");

        // Read once, bound actual bytes, and parse the exact content that was inspected.
        byte[] bytes;
        try (var input = file.getInputStream()) { bytes = input.readNBytes(MAX_BYTES + 1); }
        if (bytes.length > MAX_BYTES) throw tooLarge();
        if (bytes.length < 8 || FileMagic.valueOf(bytes) != (xlsx ? FileMagic.OOXML : FileMagic.OLE2))
            throw new CatalogException(400, "امضای واقعی فایل با پسوند آن مطابقت ندارد؛ تغییر نام یا پسوند فایل کافی نیست.");

        if (xlsx) bytes = inspectXlsx(bytes);
        else inspectXls(bytes);
        return WorkbookFactory.create(new ByteArrayInputStream(bytes));
    }

    private static CatalogException tooLarge() {
        return new CatalogException(413, "حجم فایل باید حداکثر ۵ مگابایت باشد.");
    }
    private static CatalogException invalid() { return new CatalogException(400, INVALID_MESSAGE); }
    private static CatalogException active() { return new CatalogException(400, ACTIVE_MESSAGE); }
    private static CatalogException expandedLimit() {
        return new CatalogException(400, "حجم بازشده، تعداد اجزا یا نسبت فشرده‌سازی فایل بیش از حد مجاز است.");
    }

    private static byte[] inspectXlsx(byte[] bytes) throws IOException {
        var names = new HashSet<String>();
        var output = new ByteArrayOutputStream();
        int expanded = 0;
        boolean workbookType = false;
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes));
             var checked = new ZipOutputStream(output)) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                String name = entry.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                if (names.size() >= MAX_ENTRIES) throw expandedLimit();
                if (name.startsWith("/") || name.contains("\\") || name.contains(":") || name.contains("%") ||
                    name.chars().anyMatch(Character::isISOControl) ||
                    Arrays.stream(name.split("/", -1)).anyMatch(s -> s.equals(".") || s.equals("..")) ||
                    !names.add(lower)) throw invalid();
                if (risky(lower) || lower.endsWith(".bin")) throw active();
                var content = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                for (int count; (count = zip.read(buffer)) != -1;) {
                    expanded += count;
                    if (content.size() + count > MAX_ENTRY_BYTES || expanded > MAX_EXPANDED_BYTES)
                        throw expandedLimit();
                    content.write(buffer, 0, count);
                }
                // ZipInputStream also validates the CRC and encrypted/unsupported ZIP flags.
                if (content.size() > 100 * 1024 &&
                    (double) entry.getCompressedSize() / content.size() < 0.01) throw expandedLimit();
                byte[] data = content.toByteArray();
                if (entry.isDirectory()) {
                    if (data.length != 0) throw invalid();
                    continue;
                }
                if (lower.endsWith(".xml") || lower.endsWith(".rels") || lower.endsWith(".vml")) {
                    var handler = new PackageXmlHandler(name);
                    inspectXml(data, handler);
                    workbookType |= handler.xlsxWorkbook;
                } else {
                    // Only passive image parts may accompany the XML; no arbitrary embedded files.
                    FileMagic magic = data.length < 8 ? FileMagic.UNKNOWN : FileMagic.valueOf(data);
                    boolean image = switch (magic) {
                        case PNG -> lower.endsWith(".png");
                        case JPEG -> lower.endsWith(".jpg") || lower.endsWith(".jpeg");
                        case GIF -> lower.endsWith(".gif");
                        case BMP -> lower.endsWith(".bmp");
                        case TIFF -> lower.endsWith(".tif") || lower.endsWith(".tiff");
                        case EMF -> lower.endsWith(".emf");
                        case WMF -> lower.endsWith(".wmf");
                        default -> false;
                    };
                    if (!image) throw active();
                }
                // Rebuild only inspected entries so POI cannot select a different ZIP directory view.
                checked.putNextEntry(new ZipEntry(name));
                checked.write(data);
                checked.closeEntry();
            }
        }
        if (!workbookType || !names.containsAll(Set.of("[content_types].xml", "_rels/.rels", "xl/workbook.xml")))
            throw invalid();
        return output.toByteArray();
    }

    private static boolean risky(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return Stream.of("macro", "vba", "activex", "oleobject", "embeddings/", "externallink",
            "connections", "querytable", "customui", "ctrlprop", "attachedtemplate",
            "dialogsheet").anyMatch(lower::contains);
    }

    private static void inspectXml(byte[] data, DefaultHandler handler) throws IOException {
        try {
            var factory = SAXParserFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            var reader = factory.newSAXParser().getXMLReader();
            reader.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            reader.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            reader.setContentHandler(handler);
            reader.setErrorHandler(handler);
            reader.setEntityResolver((publicId, systemId) -> { throw new SAXException("External entity rejected"); });
            reader.parse(new InputSource(new ByteArrayInputStream(data)));
        } catch (CatalogException e) {
            throw e;
        } catch (Exception e) {
            throw invalid();
        }
    }

    private static final class PackageXmlHandler extends DefaultHandler {
        private final String part;
        private int depth;
        boolean xlsxWorkbook;
        PackageXmlHandler(String part) { this.part = part; }

        @Override public void startElement(String uri, String local, String qualified, Attributes attributes) {
            if (++depth > 64) throw invalid();
            if (Set.of("oleObject", "oleLink", "ddeLink", "externalBook", "control", "connection", "queryTable").contains(local))
                throw active();
            String type = attributes.getValue("ContentType");
            if (type != null && risky(type)) throw active();
            if (part.equals("[Content_Types].xml") && local.equals("Override") &&
                "/xl/workbook.xml".equals(attributes.getValue("PartName"))) {
                if (!XLSX_MAIN.equals(type)) throw invalid();
                xlsxWorkbook = true;
            }
            if (local.equals("Relationship")) {
                String target = attributes.getValue("Target");
                String relation = attributes.getValue("Type");
                String mode = attributes.getValue("TargetMode");
                if ("External".equalsIgnoreCase(mode) || (relation != null && risky(relation)) ||
                    (target != null && (target.contains(":") || target.startsWith("//") || target.startsWith("\\\\"))))
                    throw active();
            }
            if (local.equals("definedName")) {
                String name = Objects.requireNonNullElse(attributes.getValue("name"), "").toLowerCase(Locale.ROOT);
                if (autoRunName(name)) throw active();
                for (String flag : List.of("function", "vbProcedure", "xlm")) {
                    String value = attributes.getValue(flag);
                    if ("1".equals(value) || "true".equalsIgnoreCase(value)) throw active();
                }
            }
        }
        @Override public void endElement(String uri, String local, String qualified) { depth--; }
        @Override public void error(SAXParseException e) throws SAXException { throw e; }
        @Override public void fatalError(SAXParseException e) throws SAXException { throw e; }
    }

    private static void inspectXls(byte[] bytes) throws IOException {
        try (var filesystem = new POIFSFileSystem(new ByteArrayInputStream(bytes))) {
            String workbook = null;
            for (Entry entry : filesystem.getRoot()) {
                String name = entry.getName();
                if (name.equals("EncryptedPackage") || name.equals("EncryptionInfo"))
                    throw new CatalogException(400, "فایل رمزگذاری شده است؛ یک نسخهٔ بدون رمز بارگذاری کنید.");
                // VBA projects, ObjectPool, ActiveX, embedded documents and unknown storages fail closed.
                if (entry.isDirectoryEntry()) throw active();
                if (name.equals("Workbook") || name.equals("Book")) {
                    if (workbook != null) throw invalid();
                    workbook = name;
                } else if (!name.equals("\u0005SummaryInformation") && !name.equals("\u0005DocumentSummaryInformation"))
                    throw active();
            }
            if (workbook == null) throw invalid();
            try (var input = filesystem.createDocumentInputStream(workbook)) {
                byte[] stream = input.readNBytes(MAX_BYTES + 1);
                if (stream.length > MAX_BYTES) throw tooLarge();
                inspectBiff(stream);
            }
        }
    }

    private static boolean autoRunName(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.endsWith("auto_open") || lower.endsWith("auto_close") ||
            lower.endsWith("auto_activate") || lower.endsWith("auto_deactivate");
    }

    private static int ushort(byte[] data, int offset) {
        return (data[offset] & 255) | ((data[offset + 1] & 255) << 8);
    }

    private static void inspectBiff(byte[] data) {
        // MS-XLS: BOF, BoundSheet8, Lbl and SupBook are checked independently, including hidden sheets.
        if (data.length < 8 || ushort(data, 0) != 0x0809 || ushort(data, 6) != 0x0005) throw invalid();
        for (int offset = 0; offset < data.length;) {
            // Some BIFF streams are padded to an OLE sector boundary.
            if (data[offset] == 0) {
                boolean padding = true;
                for (int i = offset; i < data.length; i++) if (data[i] != 0) { padding = false; break; }
                if (padding) return;
            }
            if (data.length - offset < 4) throw invalid();
            int id = ushort(data, offset), length = ushort(data, offset + 2), start = offset + 4;
            if (length > data.length - start) throw invalid();
            switch (id) {
                case 0x002F -> throw new CatalogException(400, "فایل رمزگذاری شده است؛ یک نسخهٔ بدون رمز بارگذاری کنید.");
                case 0x0809 -> {
                    if (length < 4) throw invalid();
                    int type = ushort(data, start + 2);
                    if (type != 0x0005 && type != 0x0010 && type != 0x0020) throw active();
                }
                case 0x0085 -> {
                    if (length < 8) throw invalid();
                    int type = data[start + 5] & 255;
                    if (type != 0 && type != 2) throw active();
                }
                case 0x0018 -> {
                    if (length < 16) throw invalid();
                    int flags = ushort(data, start);
                    if ((flags & 0x000E) != 0) throw active();
                    if ((flags & 0x0020) != 0) {
                        int builtin = data[start + 15] & 255;
                        if (builtin == 1 || builtin == 2 || builtin == 10 || builtin == 11) throw active();
                    } else {
                        int characters = data[start + 3] & 255;
                        boolean unicode = (data[start + 14] & 1) != 0;
                        int size = characters * (unicode ? 2 : 1);
                        if (size > length - 15) throw invalid();
                        String name = new String(data, start + 15, size,
                            unicode ? StandardCharsets.UTF_16LE : StandardCharsets.ISO_8859_1);
                        if (autoRunName(name)) throw active();
                    }
                }
                case 0x01AE -> {
                    if (length < 4) throw invalid();
                    if (ushort(data, start + 2) != 0x0401) throw active();
                }
                // Query tables, database queries, data connections and hyperlinks are not import data.
                case 0x00DC, 0x01AD, 0x0876, 0x01B8 -> throw active();
                default -> { }
            }
            offset = start + length;
        }
    }
}
