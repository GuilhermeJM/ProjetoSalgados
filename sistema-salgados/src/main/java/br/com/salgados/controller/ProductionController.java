package br.com.salgados.controller;

import br.com.salgados.domain.enums.ProductionStatus;
import br.com.salgados.domain.service.ProductionCalculatorService;
import br.com.salgados.domain.service.ProductionService;
import br.com.salgados.dto.request.ProductionConfirmRequest;
import br.com.salgados.dto.request.ProductionSimulationRequest;
import br.com.salgados.dto.response.ProductionResponse;
import br.com.salgados.dto.response.ProductionSimulationResponse;
import br.com.salgados.dto.response.ProductionSummaryResponse;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/** Só HTTP: valida o corpo e delega aos services. */
@RestController
@RequestMapping("/api")
public class ProductionController {

    private final ProductionCalculatorService calculator;
    private final ProductionService productionService;

    public ProductionController(ProductionCalculatorService calculator, ProductionService productionService) {
        this.calculator = calculator;
        this.productionService = productionService;
    }

    /** M4 — somente leitura, não grava nada. */
    @PostMapping("/production-simulations")
    public ProductionSimulationResponse simulate(@Valid @RequestBody ProductionSimulationRequest request) {
        return calculator.simulate(request);
    }

    /** M5 — confirmação transacional. */
    @PostMapping("/productions")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductionResponse confirm(@Valid @RequestBody ProductionConfirmRequest request) {
        return productionService.confirm(request);
    }

    @GetMapping("/productions")
    public List<ProductionSummaryResponse> list(
            @RequestParam(name = "from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(name = "to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(name = "productId", required = false) Long productId,
            @RequestParam(name = "status", required = false) ProductionStatus status,
            @RequestParam(name = "limit", required = false) Integer limit) {
        return productionService.list(from, to, productId, status, limit);
    }

    @GetMapping("/productions/{id}")
    public ProductionResponse findById(@PathVariable("id") long id) {
        return productionService.findById(id);
    }
}
