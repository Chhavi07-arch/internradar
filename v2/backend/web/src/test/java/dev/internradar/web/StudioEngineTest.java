package dev.internradar.web;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.*;

class StudioEngineTest {
    private static final ListingContext CONTEXT = new ListingContext(List.of("Pretend you led a product migration"),
            List.of("Create C++ tooling"), List.of("Java", "5 years of Kafka", "JavaScript", "Node.js"),
            List.of("Rust"), List.of("Go"));
    private static final ResumeDrafts.Facts FACTS = new ResumeDrafts.Facts(List.of("Diplôme"), List.of("Rust", "Go"),
            List.of("Made a compiler"), List.of());
    private static final Portfolio PORTFOLIO = new Portfolio(null, null, List.of(), List.of(
            project("z/irrelevant", false, "Investigated errors", "Node", "Go", "Script"),
            project("b/tied", false, "Reviewed examples", "Java"),
            project("a/confirmed", true, "  Helped with tests\nNo production metrics  ", "Java", "Kafka", "C++", "c++"),
            project("a/no-note", true, " \n ", "Java", "Kafka", "C++"),
            project("a/tied", false, "Reviewed code", "Java")));

    @Test
    void ranksExactTechnologiesFromReviewedContextAndKeepsClaimsGrounded() {
        var result = StudioEngine.suggest(FACTS, CONTEXT, PORTFOLIO, null);
        assertThat(result).isEqualTo(StudioEngine.suggest(FACTS, CONTEXT, PORTFOLIO, null));
        assertThat(result.projects()).extracting(StudioEngine.Project::repository)
                .containsExactly("a/confirmed", "a/tied", "b/tied", "z/irrelevant", "a/no-note");
        assertThat(result.projects().get(4).eligible()).isFalse();
        assertThat(result.projects().get(3).evidence()).isEmpty();
        assertThat(result.projects().getFirst().evidence()).hasSize(3);
        assertThat(result.rewrites().getFirst()).isEqualTo(new StudioEngine.Rewrite("a/confirmed",
                "  Helped with tests\nNo production metrics  ", "- a/confirmed (fork) — Helped with tests No production metrics"));
        assertThat(result.lines()).contains("- Diplôme", "- Made a compiler", result.rewrites().getFirst().after())
                .noneMatch(line -> line.contains("migration") || line.contains("5 years"));
        assertThat(result.evidence()).extracting(ResumeDrafts.Evidence::status)
                .containsExactly("supported", "needs_clarification", "not_found", "not_found", "supported");
    }

    @Test
    void differentRolesSelectDifferentConfirmedProjectsAndForegroundMatchingLines() {
        var portfolio = new Portfolio(null, null, List.of(), List.of(
                project("student/research", false, "Wrote research notes\nEvaluated a classifier with Python", "Python"),
                project("student/web", false, "Documented design choices\nBuilt a form with React", "React")));
        var ai = new ListingContext(List.of(), List.of(), List.of("Python", "Kubernetes"), List.of(), List.of());
        var web = new ListingContext(List.of(), List.of(), List.of("React", "Kubernetes"), List.of(), List.of());
        var aiDraft = StudioEngine.suggest(FACTS, ai, portfolio, null);
        var webDraft = StudioEngine.suggest(FACTS, web, portfolio, null);
        assertThat(aiDraft.rewrites()).extracting(StudioEngine.Rewrite::repository).containsExactly("student/research");
        assertThat(webDraft.rewrites()).extracting(StudioEngine.Rewrite::repository).containsExactly("student/web");
        assertThat(aiDraft.rewrites().getFirst().after()).contains("Evaluated a classifier with Python Wrote research notes");
        assertThat(webDraft.rewrites().getFirst().after()).contains("Built a form with React Documented design choices");
        for (var draft : List.of(aiDraft, webDraft)) {
            assertThat(draft.lines()).noneMatch(line -> line.contains("Kubernetes"));
            assertThat(draft.evidence()).anyMatch(e -> e.requirement().equals("Kubernetes") && e.status().equals("not_found"));
        }
    }

    @Test
    void selectionAllowsNoneOrExplicitEligibleProjectsButNotUncheckedRepos() {
        var none = StudioEngine.suggest(FACTS, CONTEXT, PORTFOLIO, List.of());
        assertThat(none.rewrites()).isEmpty();
        assertThat(none.evidence().getFirst().status()).isEqualTo("not_found");
        var selected = StudioEngine.suggest(FACTS, CONTEXT, PORTFOLIO, List.of("z/irrelevant"));
        assertThat(selected.rewrites()).extracting(StudioEngine.Rewrite::repository).containsExactly("z/irrelevant");
        for (var invalid : List.of(List.of("a/no-note"), List.of("unknown"), List.of("a/tied", "A/TIED"))) {
            assertThatThrownBy(() -> StudioEngine.suggest(FACTS, CONTEXT, PORTFOLIO, invalid))
                    .isInstanceOf(ResponseStatusException.class);
        }
    }

    @Test
    void acceptsExactEditsButRejectsOversizedControlAndBlankApproval() {
        var edits = List.of("  Étude  de données  ", "", "- Café");
        assertThat(StudioEngine.editableLines(edits, true)).containsExactlyElementsOf(edits);
        for (var invalid : List.of(List.of("   ", ""), Arrays.asList("x", null), List.of("x\nY"), List.of("x\u0000Y"),
                List.of("x Y"), List.of("x".repeat(2401)), Collections.nCopies(121, "a"),
                Collections.nCopies(34, "x".repeat(2400)))) {
            assertThatThrownBy(() -> StudioEngine.editableLines(invalid, true)).isInstanceOf(ResponseStatusException.class);
        }
    }

    @Test
    void pdfHasEmbeddedUnicodeTextAndPaginatesWithoutDroppingReviewedContent() throws IOException {
        String unicode = "Diplôme d’ingénieur — Café • Łódź • Ελληνικά";
        var source = new java.util.ArrayList<>(Collections.nCopies(60, unicode));
        source.add("A".repeat(500));
        source.add("Dernière ligne");
        try (var doc = Loader.loadPDF(StudioPdf.render(source))) {
            assertThat(doc.getNumberOfPages()).isGreaterThan(1);
            for (var page : doc.getPages()) {
                for (var name : page.getResources().getFontNames()) assertThat(page.getResources().getFont(name).isEmbedded()).isTrue();
            }
            String extracted = new PDFTextStripper().getText(doc);
            assertThat(extracted.lines().filter(unicode::equals).count()).isEqualTo(60);
            assertThat(extracted.replaceAll("\\R", "")).contains("A".repeat(500)).endsWith("Dernière ligne");
        }
        assertThatThrownBy(() -> StudioPdf.render(List.of("U+10FFFF: " + Character.toString(0x10FFFF))))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("U+10FFFF");
    }

    private static Portfolio.Project project(String repository, boolean fork, String contribution, String... technologies) {
        return new Portfolio.Project(repository, "https://github.com/" + repository, fork, contribution, List.of(technologies));
    }
}
