package com.swhackathon.peggi.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("SW융합대학 안내 API")
                        .version("v1")
                        .description("수원대학교 지능형SW융합대학 안내 사이트의 백엔드입니다. "
                                + "학과 카드 클릭 수, LLM 학과 안내 챗봇(SSE), 캠퍼스 건물 사이 이동 시간을 제공합니다."))
                // 문서 화면(/docs)이 열린 주소로 요청을 보낸다. 터널 뒤에서는 서버가 스스로 만드는 http 주소가 맞지 않는다.
                .servers(List.of(new Server().url("/").description("이 서버")));
    }
}
