package dev.internradar.web;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ResumeDraftsTest {
    private static final UUID OWNER = UUID.fromString("7c98aa82-40eb-48e6-a64b-b9515b226092");
    private static final ResumeDrafts.Listing LISTING = new ResumeDrafts.Listing(
            UUID.fromString("6f5e2338-b85a-48ee-a526-65410c18c7bf"), "Example internship", "Example", "https://example.test/jobs/1");

    @Test
    void draftReordersOnlyConfirmedFactsAndDoesNotRenderPastedRequirements() {
        var facts = ResumeDrafts.confirmedFacts(new ResumeDrafts.Facts(List.of("B.Tech — 2028"), List.of("Java", "C++", "Python"),
                List.of("JavaScript gallery", "Wrote a Python tool", "C++ parser"), List.of("Lab assistant")));
        var preview = ResumeDrafts.generate(OWNER, LISTING, facts, List.of("• Knowledge of Python.", "C++", "Lead a team of 50"));
        assertThat(preview.text()).isEqualTo("""
                Education
                - B.Tech — 2028

                Skills
                - C++
                - Python
                - Java

                Projects
                - Wrote a Python tool
                - C++ parser
                - JavaScript gallery

                Experience
                - Lab assistant
                """);
        assertThat(preview.evidence()).containsExactly(
                new ResumeDrafts.Evidence("• Knowledge of Python.", "supported", List.of("Python")),
                new ResumeDrafts.Evidence("C++", "supported", List.of("C++")),
                new ResumeDrafts.Evidence("Lead a team of 50", "not_found", List.of()));
        assertThat(preview).isEqualTo(ResumeDrafts.generate(OWNER, LISTING, facts, List.of("• Knowledge of Python.", "C++", "Lead a team of 50")));
    }

    @Test
    void evidenceChecksExactPhrasesAndNeverInfersQualificationFromAMention() {
        var facts = new ResumeDrafts.Facts(List.of("AWS program"), List.of("Java", "C", "C++", "SQL", "Node", "React Native"),
                List.of("Built systems with AWS"), List.of("Programmed in AWS"));
        var requirements = List.of("JavaScript", "C#", "Node.js", "PostgreSQL", "AWS", "3+ years of Java", "Java and SQL",
                "No Java required", "C++ and Rust", "SKILL:   SQL", "familiarity with react native");
        var evidence = ResumeDrafts.generate(OWNER, LISTING, facts, requirements).evidence();
        assertThat(evidence.stream().map(ResumeDrafts.Evidence::status)).containsExactly("not_found", "not_found", "not_found",
                "not_found", "not_found", "needs_clarification", "needs_clarification", "needs_clarification",
                "needs_clarification", "supported", "supported");
        assertThat(evidence.get(6).matchedSkills()).containsExactly("Java", "SQL");
        assertThat(evidence.get(8).matchedSkills()).containsExactly("C++");
    }

    @Test
    void digestBindsOwnerListingFactsAndEvidenceEvenWhenDraftBytesAreUnchanged() {
        var facts = new ResumeDrafts.Facts(List.of(), List.of("Python", "Java"), List.of(), List.of());
        var preview = ResumeDrafts.generate(OWNER, LISTING, facts, List.of("Java"));
        var changedFacts = new ResumeDrafts.Facts(List.of(), List.of("Java", "Python"), List.of(), List.of());
        var changedListing = new ResumeDrafts.Listing(LISTING.id(), "Edited title", LISTING.company(), LISTING.url());
        var changes = List.of(ResumeDrafts.generate(OWNER, LISTING, changedFacts, List.of("Java")),
                ResumeDrafts.generate(OWNER, LISTING, facts, List.of("Skill: Java")),
                ResumeDrafts.generate(UUID.randomUUID(), LISTING, facts, List.of("Java")),
                ResumeDrafts.generate(OWNER, changedListing, facts, List.of("Java")));
        assertThat(preview.digest()).matches("[a-f0-9]{64}");
        assertThat(changes).allSatisfy(change -> {
            assertThat(change.text()).isEqualTo(preview.text());
            assertThat(change.digest()).isNotEqualTo(preview.digest());
        });
    }

    @Test
    void validatesOptionalRequirementsAndRejectsOversizedOrNonSingleLineInputs() {
        assertThat(ResumeDrafts.requirements(null)).isEmpty();
        assertThat(ResumeDrafts.requirements(List.of("  Java  "))).containsExactly("Java");
        var invalid = List.of(List.of(""), List.of(" "), List.of("a\u0000b"), List.of("a\nb"), List.of("a b"), List.of("\uD800"),
                List.of("x".repeat(501)), Collections.nCopies(26, "Java"));
        assertThat(invalid).allSatisfy(lines -> assertThatThrownBy(() -> ResumeDrafts.requirements(lines))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400 BAD_REQUEST"));
        assertThatThrownBy(() -> ResumeDrafts.confirmedFacts(new ResumeDrafts.Facts(List.of(), null, List.of(), List.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400 BAD_REQUEST");
        assertThatThrownBy(() -> ResumeDrafts.confirmedFacts(new ResumeDrafts.Facts(List.of(), List.of("x".repeat(101)), List.of(), List.of())))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("400 BAD_REQUEST");
    }
}
