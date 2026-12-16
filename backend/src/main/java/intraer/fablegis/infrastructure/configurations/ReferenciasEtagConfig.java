package intraer.fablegis.infrastructure.configurations;

import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.ShallowEtagHeaderFilter;

// ETag nas listas de referência (assuntos básicos, espécies normativas, organizações militares). Essas respostas já levam
// "Cache-Control: private, max-age=300" -- por 5 minutos o navegador nem pergunta ao servidor. Passado esse prazo, sem o ETag ele
// baixaria a lista inteira de novo (53 KB os assuntos, 34 KB as OMs) mesmo sem nada ter mudado; com o ETag ele pergunta "mudou?" e o
// servidor responde 304, sem corpo. O filtro só atinge estes caminhos, nunca o resto da API (PDF e fluxos em tempo real ficam de fora).
@Configuration
public class ReferenciasEtagConfig {

    @Bean
    public FilterRegistrationBean<ShallowEtagHeaderFilter> etagDasListasDeReferencia() {
        FilterRegistrationBean<ShallowEtagHeaderFilter> registro = new FilterRegistrationBean<>(new ShallowEtagHeaderFilter());
        registro.addUrlPatterns("/v1/assunto-basico/obter-todos", "/v1/especie-normativa/obter-todos", "/v1/organizacoes-militares");
        registro.setName("etagDasListasDeReferencia");
        return registro;
    }
}
