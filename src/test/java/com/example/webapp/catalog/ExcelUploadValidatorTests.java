package com.example.webapp.catalog;

import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import java.util.zip.*;
import static org.assertj.core.api.Assertions.*;

class ExcelUploadValidatorTests {
    @ParameterizedTest @ValueSource(booleans={true,false})
    void acceptsNormalWorkbooksAndUppercaseExtensionRegardlessOfClientMime(boolean xlsx) throws Exception {
        try (var book=ExcelUploadValidator.open(upload(workbook(xlsx),xlsx?"کارکنان.XLSX":"کارکنان.XLS"))) {
            assertThat(book.getSheetAt(0).getRow(1).getCell(0).getStringCellValue()).isEqualTo("SEC-001");
        }
    }

    @ParameterizedTest @ValueSource(strings={"data.xlsm","data.xlsb","data.xltm","data.csv","data.xlsx.exe",
        "data.xlsx ","data.xlsx%00.exe","data.xlsx:payload","../data.xlsx","", ".xlsx"})
    void rejectsUnapprovedExtensionsAndAmbiguousNames(String name) throws Exception {
        rejected(workbook(true),name,"");
    }

    @ParameterizedTest @ValueSource(strings={"MZ executable payload","<html>not a workbook</html>","plain CSV,data","%PDF-1.7 fake"})
    void rejectsForgedMimeAndRenamedNonExcelFiles(String data) {
        rejected(data.getBytes(StandardCharsets.UTF_8),"data.xlsx","امضای");
        rejected(data.getBytes(StandardCharsets.UTF_8),"data.xls","امضای");
    }

    @Test void requiresSignatureToMatchEachExtension() throws Exception {
        rejected(workbook(false),"wrong.xlsx","امضای");
        rejected(workbook(true),"wrong.xls","امضای");
    }

    @Test void rejectsGenericZipAndOleContainers() throws Exception {
        rejected(zip(Map.of("anything.xml","<root/>".getBytes(StandardCharsets.UTF_8))),"data.xlsx","ساختار");
        try(var fs=new POIFSFileSystem();var out=new ByteArrayOutputStream()) {
            fs.createDocument(new ByteArrayInputStream(new byte[]{1,2,3}),"WordDocument");
            fs.writeFilesystem(out);
            rejected(out.toByteArray(),"data.xls","");
        }
    }

    @ParameterizedTest @ValueSource(strings={"xl/vbaProject.bin","xl/embeddings/object.bin","xl/activeX/control.bin",
        "xl/macrosheets/sheet2.xml","xl/externallinks/link.xml","xl/queryTables/table.xml","customUI/customUI.xml"})
    void rejectsUnreferencedActivePartsIncludingHiddenMacroSheets(String part) throws Exception {
        var entries=unzip(workbook(true));entries.put(part,"<root/>".getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"data.xlsx","ماکرو");
    }

    @Test void rejectsRenamedMacroWorkbookByContentTypeWithoutVbaPart() throws Exception {
        var entries=unzip(workbook(true));
        String types=new String(entries.get("[Content_Types].xml"),StandardCharsets.UTF_8)
            .replace("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml",
                     "application/vnd.ms-excel.sheet.macroEnabled.main+xml");
        entries.put("[Content_Types].xml",types.getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"renamed.xlsx","ماکرو");
    }

    @Test void rejectsVbaRelationshipEvenWhenPayloadHasAnInnocentName() throws Exception {
        var entries=unzip(workbook(true));
        entries.put("xl/_rels/hidden.xml.rels",("""
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.microsoft.com/office/2006/relationships/vbaProject" Target="innocent.xml"/>
            </Relationships>""").getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"renamed.xlsx","ماکرو");
    }

    @Test void rejectsExternalRelationshipsAndXmlEntitiesWithoutResolvingThem() throws Exception {
        var entries=unzip(workbook(true));
        entries.put("xl/_rels/hidden.xml.rels",("""
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
            <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" TargetMode="External" Target="https://example.invalid/blocked"/>
            </Relationships>""").getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"data.xlsx","ماکرو");
        entries=unzip(workbook(true));
        entries.put("customXml/item1.xml",("""
            <!DOCTYPE root [<!ENTITY xxe SYSTEM "file:///must-not-be-read">]>
            <root>&xxe;</root>""").getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"data.xlsx","ساختار");
    }

    @Test void rejectsAutoRunAndProcedureDefinedNames() throws Exception {
        for (String name : List.of("<definedName name=\"Auto_Open\">Sheet1!A1</definedName>",
            "<definedName name=\"Normal\" xlm=\"1\">Sheet1!A1</definedName>")) {
            var entries=unzip(workbook(true));
            var xml=new String(entries.get("xl/workbook.xml"),StandardCharsets.UTF_8)
                .replace("</workbook>","<definedNames>"+name+"</definedNames></workbook>");
            entries.put("xl/workbook.xml",xml.getBytes(StandardCharsets.UTF_8));
            rejected(zip(entries),"data.xlsx","ماکرو");
        }
    }

    @Test void rejectsPathTraversalDuplicateNamesAndCompressionBombs() throws Exception {
        var entries=unzip(workbook(true));entries.put("../hidden.xml","<root/>".getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"data.xlsx","ساختار");
        entries=unzip(workbook(true));entries.put("XL/workbook.xml",entries.get("xl/workbook.xml"));
        rejected(zip(entries),"data.xlsx","ساختار");
        entries=unzip(workbook(true));
        entries.put("customXml/huge.xml",("<root>"+"A".repeat(200_000)+"</root>").getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"data.xlsx","فشرده");
    }

    @Test void boundsEntryCountExpandedEntryAndTotalExpandedBytes() throws Exception {
        var entries=unzip(workbook(true));
        for(int i=0;i<ExcelUploadValidator.MAX_ENTRIES;i++)
            entries.put("customXml/part"+i+".xml","<root/>".getBytes(StandardCharsets.UTF_8));
        rejected(zip(entries),"data.xlsx","فشرده");
        entries=unzip(workbook(true));
        entries.put("customXml/large.xml",new byte[ExcelUploadValidator.MAX_ENTRY_BYTES+1]);
        rejected(zip(entries),"data.xlsx","فشرده");
        entries=unzip(workbook(true));
        var random=new Random(42);var content=new StringBuilder("<root>");
        for(int i=0;i<20_000;i++) content.append((char)('a'+random.nextInt(26)));
        content.append("</root>");
        byte[] moderatelyCompressed=content.toString().getBytes(StandardCharsets.UTF_8);
        // Repetition inside each part stays above the 1% minimum ratio, but aggregate size exceeds 32 MiB.
        String body=new String(moderatelyCompressed,StandardCharsets.UTF_8);
        byte[] repeated=("<root>"+body.repeat(200)+"</root>").getBytes(StandardCharsets.UTF_8);
        for(int i=0;i<9;i++) entries.put("customXml/total"+i+".xml",repeated);
        byte[] archive=zip(entries);
        assertThat(archive.length).isLessThan(ExcelUploadValidator.MAX_BYTES);
        rejected(archive,"data.xlsx","فشرده");
    }

    @Test void boundsActualBytesAndRejectsEmptyFiles() throws Exception {
        var file=new MockMultipartFile("file","data.xlsx","application/octet-stream",new byte[ExcelUploadValidator.MAX_BYTES+1]) {
            @Override public long getSize(){return 1;}
        };
        assertThatThrownBy(()->ExcelUploadValidator.open(file)).isInstanceOfSatisfying(CatalogException.class,e->assertThat(e.status()).isEqualTo(413));
        rejected(new byte[0],"data.xlsx","خالی");
    }

    @ParameterizedTest @ValueSource(strings={"_VBA_PROJECT_CUR","ObjectPool","VBA"})
    void rejectsVbaAndEmbeddedOleStorageInLegacyWorkbooks(String directory) throws Exception {
        rejected(rewriteOle(workbook(false),fs->fs.getRoot().createDirectory(directory)),"data.xls","ماکرو");
    }

    @Test void rejectsLegacyMacroSheetsEvenWhenHiddenAndNoVbaStorageExists() throws Exception {
        byte[] macro=changeBiff(workbook(false),data->{
            int start=record(data,0x0085,0);data[start+4]=2;data[start+5]=1;
        });
        rejected(macro,"hidden.xls","ماکرو");
        byte[] bof=changeBiff(workbook(false),data->{
            int first=record(data,0x0809,0), sheet=record(data,0x0809,first);
            data[sheet+2]=0x40;data[sheet+3]=0;
        });
        rejected(bof,"macro.xls","ماکرو");
    }

    @Test void rejectsLegacyExternalWorkbookReferencesAndMacroNames() throws Exception {
        byte[] normal;
        try(var book=new HSSFWorkbook();var external=new HSSFWorkbook()) {
            book.createSheet("Sheet1").createRow(0).createCell(0).setCellValue("data");
            external.createSheet("External");
            book.linkExternalWorkbook("remote.xls",external);
            normal=bytes(book);
        }
        rejected(normal,"external.xls","ماکرو");
        try(var book=new HSSFWorkbook()) {
            book.createSheet("Sheet1");
            var name=book.createName();name.setNameName("NamedRange");name.setRefersToFormula("Sheet1!$A$1");
            byte[] procedure=changeBiff(bytes(book),data->{int start=record(data,0x0018,0);data[start]|=0x08;});
            rejected(procedure,"procedure.xls","ماکرو");
        }
    }

    @ParameterizedTest @ValueSource(strings={"Auto_Open","AUTO_CLOSE","Auto_Activate","Auto_Deactivate"})
    void rejectsLegacyAutoRunNamesEvenWithoutMacroFlags(String automatic) throws Exception {
        try(var book=new HSSFWorkbook()) {
            book.createSheet("Sheet1");
            var name=book.createName();name.setNameName(automatic);name.setRefersToFormula("Sheet1!$A$1");
            rejected(bytes(book),"auto.xls","ماکرو");
        }
    }

    @ParameterizedTest @ValueSource(ints={1,2,10,11})
    void rejectsLegacyBuiltinAutoRunNames(int code) throws Exception {
        try(var book=new HSSFWorkbook()) {
            book.createSheet("Sheet1");
            var name=book.createName();name.setNameName("NamedRange");name.setRefersToFormula("Sheet1!$A$1");
            byte[] automatic=changeBiff(bytes(book),data->{
                int start=record(data,0x0018,0);
                data[start]|=0x20;data[start+3]=1;data[start+15]=(byte)code;
            });
            rejected(automatic,"builtin.xls","ماکرو");
        }
    }

    @Test void preservesOrdinaryLegacyNamedRangesAndPrintArea() throws Exception {
        try(var book=new HSSFWorkbook()) {
            book.createSheet("Sheet1").createRow(0).createCell(0).setCellValue("data");
            var name=book.createName();name.setNameName("NamedRange");name.setRefersToFormula("Sheet1!$A$1");
            book.setPrintArea(0,0,3,0,20);
            try(var checked=ExcelUploadValidator.open(upload(bytes(book),"normal.xls"))) {
                assertThat(checked.getName("NamedRange")).isNotNull();
                assertThat(checked.getPrintArea(0)).isNotEmpty();
            }
        }
    }

    static MockMultipartFile upload(byte[] bytes,String name) {
        return new MockMultipartFile("file",name,"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",bytes);
    }
    static void rejected(byte[] bytes,String name,String message) {
        assertThatThrownBy(()->{try(var ignored=ExcelUploadValidator.open(upload(bytes,name))) {}})
            .isInstanceOfSatisfying(CatalogException.class,e->{assertThat(e.status()).isEqualTo(400);assertThat(e.getMessage()).contains(message);});
    }
    static byte[] workbook(boolean xlsx) throws Exception {
        try(Workbook book=xlsx?new XSSFWorkbook():new HSSFWorkbook()) {
            var sheet=book.createSheet("Sheet1");
            var header=sheet.createRow(0);header.createCell(0).setCellValue("code");header.createCell(1).setCellValue("title");
            var row=sheet.createRow(1);row.createCell(0).setCellValue("SEC-001");row.createCell(1).setCellValue("داده آزمایشی");
            return bytes(book);
        }
    }
    static byte[] bytes(Workbook book) throws IOException {var out=new ByteArrayOutputStream();book.write(out);return out.toByteArray();}
    static Map<String,byte[]> unzip(byte[] bytes) throws IOException {
        var result=new LinkedHashMap<String,byte[]>();
        try(var zip=new ZipInputStream(new ByteArrayInputStream(bytes))) {
            for(ZipEntry entry;(entry=zip.getNextEntry())!=null;)result.put(entry.getName(),zip.readAllBytes());
        }return result;
    }
    static byte[] zip(Map<String,byte[]> entries) throws IOException {
        var out=new ByteArrayOutputStream();
        try(var zip=new ZipOutputStream(out)) {
            for(var entry:entries.entrySet()){zip.putNextEntry(new ZipEntry(entry.getKey()));zip.write(entry.getValue());zip.closeEntry();}
        }return out.toByteArray();
    }
    interface OleChange {void apply(POIFSFileSystem filesystem) throws IOException;}
    static byte[] rewriteOle(byte[] bytes,OleChange change) throws IOException {
        try(var fs=new POIFSFileSystem(new ByteArrayInputStream(bytes));var out=new ByteArrayOutputStream()) {
            change.apply(fs);fs.writeFilesystem(out);return out.toByteArray();
        }
    }
    static byte[] changeBiff(byte[] bytes,Consumer<byte[]> change) throws IOException {
        return rewriteOle(bytes,fs->{
            byte[] data;try(var stream=fs.createDocumentInputStream("Workbook")){data=stream.readAllBytes();}
            change.accept(data);fs.getRoot().getEntry("Workbook").delete();
            fs.createDocument(new ByteArrayInputStream(data),"Workbook");
        });
    }
    static int record(byte[] data,int requested,int from) {
        for(int pos=0;pos+4<=data.length;) {
            int id=(data[pos]&255)|((data[pos+1]&255)<<8);
            int len=(data[pos+2]&255)|((data[pos+3]&255)<<8);
            if(id==requested&&pos>=from)return pos+4;
            pos+=4+len;
        }throw new AssertionError("BIFF record not found: "+requested);
    }
}
