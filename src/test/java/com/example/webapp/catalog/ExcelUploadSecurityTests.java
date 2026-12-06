package com.example.webapp.catalog;

import com.example.webapp.security.SecurityTestClient;
import com.example.webapp.security.SecurityTestConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static com.example.webapp.catalog.ExcelUploadValidatorTests.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties="spring.datasource.url=jdbc:h2:mem:excel-file-security-tests;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@Import(SecurityTestConfiguration.class)
class ExcelUploadSecurityTests {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;

    @ParameterizedTest @ValueSource(strings={"employees","jobs","courses"})
    void checksSignatureExtensionAndActiveContentOnBothEndpointsWithoutWriting(String catalog) throws Exception {
        var client=SecurityTestClient.shared(port);
        var entries=unzip(workbook(true));
        entries.put("xl/vbaProject.bin",new byte[]{1,2,3,4});
        byte[] macro=zip(entries);
        byte[] legacy=workbook(false);
        var before=counts();
        for(boolean preview:List.of(true,false)) {
            var forged=send(client,catalog,preview,"fake.xlsx","<html>forged content</html>".getBytes(StandardCharsets.UTF_8));
            assertThat(forged.statusCode()).as(forged.body()).isEqualTo(400);
            assertThat(forged.body()).contains("امضای");
            var renamed=send(client,catalog,preview,"fake.xlsx",legacy);
            assertThat(renamed.statusCode()).as(renamed.body()).isEqualTo(400);
            assertThat(renamed.body()).contains("امضای");
            var extension=send(client,catalog,preview,"macros.xlsm",macro);
            assertThat(extension.statusCode()).as(extension.body()).isEqualTo(400);
            var active=send(client,catalog,preview,"renamed.xlsx",macro);
            assertThat(active.statusCode()).as(active.body()).isEqualTo(400);
            assertThat(active.body()).contains("ماکرو");
        }
        assertThat(counts()).isEqualTo(before);
    }

    @ParameterizedTest @ValueSource(strings={"employees","jobs","courses"})
    void rejectsLegacyHiddenMacroSheetAtPreviewAndCommit(String catalog) throws Exception {
        byte[] macro=changeBiff(workbook(false),data->{
            int start=record(data,0x0085,0);data[start+4]=2;data[start+5]=1;
        });
        var client=SecurityTestClient.shared(port);var before=counts();
        for(boolean preview:List.of(true,false)) {
            var response=send(client,catalog,preview,"hidden.xls",macro);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
            assertThat(response.body()).contains("ماکرو");
        }
        assertThat(counts()).isEqualTo(before);
    }

    private List<Integer> counts() {
        return List.of("employees","jobs","courses").stream()
            .map(table->jdbc.queryForObject("SELECT COUNT(*) FROM "+table,Integer.class)).toList();
    }
    private HttpResponse<String> send(SecurityTestClient client,String catalog,boolean preview,String filename,byte[] bytes) throws Exception {
        String boundary="ExcelSecurity"+UUID.randomUUID();client.refreshCsrf();
        byte[] header=("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\""+filename+"\"\r\n"+
            "Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] footer=("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.UTF_8);
        return client.http.send(HttpRequest.newBuilder(client.uri("/api/"+catalog+"/import"+(preview?"/preview":"")))
            .header("Content-Type","multipart/form-data; boundary="+boundary).header("X-CSRF-TOKEN",client.csrf)
            .POST(HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofByteArray(header),
                HttpRequest.BodyPublishers.ofByteArray(bytes),HttpRequest.BodyPublishers.ofByteArray(footer))).build(),
            HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }
}
