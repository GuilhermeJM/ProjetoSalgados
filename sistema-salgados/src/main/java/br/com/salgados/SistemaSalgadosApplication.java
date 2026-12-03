package br.com.salgados;

import br.com.salgados.config.PendingRestore;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SistemaSalgadosApplication {

	public static void main(String[] args) {
		PendingRestore.applyIfPending(PendingRestore.defaultDataDir()); // plano B da restauração (M6a)
		SpringApplication.run(SistemaSalgadosApplication.class, args);
	}

}
