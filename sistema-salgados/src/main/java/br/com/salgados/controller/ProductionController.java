package br.com.salgados.controller;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.salgados.domain.service.ProductionCalculatorService;
import br.com.salgados.dto.request.ProductionSimulationRequest;
import br.com.salgados.dto.response.ProductionSimulationResponse;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api")
public class ProductionController {

    private final ProductionCalculatorService calculator;

    public ProductionController(ProductionCalculatorService calculator) {
        this.calculator = calculator;
    }

    /** Simula sem gravar nada. Responde 200 (não é criação de recurso). */
    @PostMapping("/production-simulations")
    public ProductionSimulationResponse simulate(@Valid @RequestBody ProductionSimulationRequest request) {
        return calculator.simulate(request);
    }
}