package dev.internradar.research;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Headlines are real, copied from Entrackr / Inc42 / YourStory feeds on 2026-11-18. */
class HeadlineParserTest {
    @ParameterizedTest
    @CsvSource(delimiter = '|', nullValues = "-", textBlock = """
            Physical AI startup Humyn Labs raises $47 Mn in equity and debt | Humyn Labs | $47 Mn | - | -
            IvyCap Ventures leads $11 Mn Series B round in robotics company Botsync | Botsync | $11 Mn | Series B | IvyCap Ventures
            AI video production startup Lemonpeel raises $1 Mn in pre-seed round led by Shastra VC | Lemonpeel | $1 Mn | Pre-Seed | Shastra VC
            Soket AI Raises $4 Mn From Bajaj Finserv To Expand Its AI Model Horizon | Soket AI | $4 Mn | - | Bajaj Finserv
            Recove Ventures Nets ₹56 Cr To Expand Recycling Business | Recove Ventures | ₹56 Cr | - | -
            Coimbatore-based industrial AI startup CountAI raises Rs 10 crore from Equirus InnovateX | CountAI | Rs 10 crore | - | Equirus InnovateX
            Bengaluru's lending app Olyv raises $6 million as it chases $1 billion AUM by FY29 | Olyv | $6 million | - | -
            Ex-TVF director's AI video startup Lemonpeel raises $1 million to build its platform | Lemonpeel | $1 million | - | -
            altM raises $10.3M in Series A funding led by Rainmatter, Mela Ventures | altM | $10.3M | Series A | Rainmatter
            Can an AI agent run a factory? Morsa raises $1.5 million to find out | Morsa | $1.5 million | - | -
            Exclusive: Shree Anandhaas raises Rs 110 Cr, valuation jumps to Rs 1,900 Cr | Shree Anandhaas | Rs 110 Cr | - | -
            """)
    void parsesHeadline(String headline, String company, String amount, String round, String lead) {
        var deal = HeadlineParser.parse(headline);
        assertNotNull(deal, headline);
        assertEquals(List.of(company, amount), List.of(deal.company(), deal.amountText()));
        assertEquals(round, deal.round());
        assertEquals(lead, deal.leadInvestors());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Deeptech Startup Enerzolve To Raise $20 Mn From Jungle Ventures, Others",
            "Daksham Capital raises Rs 125 Cr in first close of Rs 300 Cr fund",
            "Norwest closes $4B fund to back AI, healthcare and financial infra",
            "Ribbit Capital sells Rs 1,905 Cr stake in Groww through block deal",
            "Moglix posts Rs 6,129 Cr revenue and Rs 160 Cr loss in FY26",
            "Blinkit Brings GTA 6 To 11 Cities Ahead Of Launch",
            "Zepto raises funds", // no amount
    })
    void rejectsNonRounds(String headline) {
        assertNull(HeadlineParser.parse(headline));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource(delimiter = '|', value = {
            "Hindi-first edtech Vidyakul raises Rs 10 crore from Dell Foundation|Vidyakul",
            "IIT Kharagpur batchmates' Unsiloed AI raises $7.5 million led by Felicis|Unsiloed AI",
            "Angel One-backed Ionic Wealth raises Rs 177 crore in angel round|Ionic Wealth",
            "Long bootstrapped, Redbrick Offices raises Rs 630 crore from Abakkus|Redbrick Offices",
            "Ahmedabad recycler NEPRA raises Rs 110 crore from PIDG|NEPRA",
            "Lender to kirana owners and dairy farmers, InPrime Finserv raises Rs 101 crore from FMO|InPrime Finserv",
            "Matters.AI raises Rs 115 crore in Pre-Series A round|Matters.AI",
            "altM raises $10.3M in Series A funding led by Rainmatter|altM"})
    void stripsDescriptionsFromRealHeadlines(String headline, String company) {
        assertEquals(company, HeadlineParser.parse(headline).company());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
            "From Finnable To M — Indian Startups Raised About $147 Mn This Week",
            "Capri Global raises $30M in bonds from BlueOrchard Microfinance",
            "Urban Company raises Rs 2,500 Cr from anchor investors"})
    void rejectsRoundupsAndCorporateDebt(String headline) {
        assertNull(HeadlineParser.parse(headline));
    }

    @Test
    void flagsTechHeadlines() {
        assertTrue(HeadlineParser.parse("Soket AI Raises $4 Mn From Bajaj Finserv").tech());
        assertTrue(HeadlineParser.parse("Botsync Raises $11 Mn To Connect Robots And Machines").tech());
        assertFalse(HeadlineParser.parse("Egg brand Henfruit raises $15 Mn from Lok Capital").tech());
    }

    @Test
    void convertsAmounts() {
        assertEquals(47e6, HeadlineParser.parseAmount("$47 Mn").usd());
        assertEquals(1.9e9, HeadlineParser.parseAmount("$1.9 billion").usd());
        assertEquals(1905e7 / HeadlineParser.INR_PER_USD, HeadlineParser.parseAmount("Rs 1,905 Cr").usd(), 1e-6);
        assertEquals(5e5 / 88.0, HeadlineParser.parseAmount("INR 5 lakh").usd(), 1e-6);
        assertNull(HeadlineParser.parseAmount("no money here"));
        var deal = HeadlineParser.parse("Recove Ventures Nets ₹56 Cr To Expand Recycling Business");
        assertEquals("₹56 Cr", deal.amountText());
        assertEquals(Math.round(56e7 / 88.0), deal.amountUsd());
        assertEquals(47_000_000L, HeadlineParser.parse("Physical AI startup Humyn Labs raises $47 Mn").amountUsd());
    }

    @Test
    void collapsesPaddedTitles() {
        assertEquals("Botsync", HeadlineParser.parse("  Botsync\r\n raises $11M ").company());
    }

    @Test
    void derivesSectorsFromHeadlineWordsOnly() {
        assertEquals(List.of("AI", "Robotics"),
                HeadlineParser.parse("AI startup Botsync raises $11 Mn to build warehouse robots").sectors());
        assertEquals(List.of("Fintech"),
                HeadlineParser.parse("Bengaluru's lending app Olyv raises $6 million").sectors());
        assertEquals(List.of("Climate"),
                HeadlineParser.parse("Recove Ventures Nets ₹56 Cr To Expand Recycling Business").sectors());
        assertEquals(List.of(), HeadlineParser.parse("Egg brand Henfruit raises $15 Mn from Lok Capital").sectors());
        assertEquals(Arrays.asList("SaaS", "DevTools"),
                HeadlineParser.parse("Developer platform Acme raises $3 Mn for its SaaS").sectors());
    }

    @Test
    void titleCasesLikePython() {
        assertEquals("Pre-Series A", HeadlineParser.titleCase("pre-series a"));
        assertEquals("Venture Debt", HeadlineParser.titleCase("VENTURE debt"));
    }
}
