package com.dayclose.knowledge;

import com.dayclose.web.TenantContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/knowledge")
public class KnowledgeController {
    private final KnowledgeBase knowledge;
    private final AnswerGenerator generator;

    public KnowledgeController(KnowledgeBase knowledge, AnswerGenerator generator) {
        this.knowledge = knowledge;
        this.generator = generator;
    }

    public record Document(@NotBlank @Pattern(regexp="faq|catalog|policy") String kind,
                           @NotBlank @Size(max=200) String title, @NotBlank @Size(max=50000) String body) {}
    public record Question(@NotBlank @Size(max=1000) String question, @Min(1) @Max(5) Integer limit) {}

    @PutMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void put(@PathVariable UUID id, @RequestBody @Valid Document doc) {
        TenantContext.requireOwner();
        knowledge.put(TenantContext.require(), id, doc.kind(), doc.title(), doc.body());
    }

    @DeleteMapping("/documents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        TenantContext.requireOwner();
        knowledge.remove(TenantContext.require(), id);
    }

    @PostMapping("/search")
    public List<KnowledgeBase.Source> search(@RequestBody @Valid Question query) {
        return knowledge.search(TenantContext.require(), query.question(), query.limit() == null ? 3 : query.limit());
    }

    @PostMapping("/ask")
    public AnswerGenerator.Answer ask(@RequestBody @Valid Question query) {
        return generator.generate(query.question(), search(query));
    }
}
