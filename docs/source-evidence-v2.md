# InternRadar v2 source evidence

## Source evidence matrix (2026-11-30)
Evidence levels: existing runtime counts are not a license; documentation for employer careers pages does not grant general redistribution; public pages alone are link-outs. No paid or authenticated path will be enabled. “Unconfirmed” is not a claim the API does not exist. Freshness for link-outs/partner routes is unmeasured; existing boards poll every 30 min and RSS every 6 hours, not guarantees of job freshness.

| Platform | Verified or open evidence; relevance | Action |
|---|---|---|
| Greenhouse | [Job Board API](https://developers.greenhouse.io/job-board.html); existing India employer boards; public reads distinct from authenticated submission | Keep existing link-first employer coverage; add boards only after official domain linkage and documented permitted use |
| Lever | [Postings API](https://github.com/lever/postings-api); existing India boards including CRED and Meesho | Same; preserve commitment/workplace and application link |
| Ashby | [Public posting API](https://developers.ashbyhq.com/docs/public-job-posting-api); existing India boards incl. Sarvam; never export unlisted roles | Same; prioritize verified AI startup employers |
| SmartRecruiters | [Posting API](https://developers.smartrecruiters.com/docs/endpoints); [Freshworks official careers](https://www.freshworks.com/company/careers/) points to employer board; probe found 30 India jobs, not an internship count | Candidate employer adapter only if documented intended use permits this pilot; bounded full pagination, otherwise employer link-out |
| Workable | [Public careers endpoint](https://help.workable.com/hc/en-us/articles/115012771647-Using-the-Workable-API-to-create-a-careers-page), distinct from authenticated SPI; employer/India internship coverage and redistribution unconfirmed | Employer link-out until verified employer and permitted scope |
| Workday | Employer career sites; no applicable documented anonymous aggregation path established | Employer link-out, no private/undocumented interfaces |
| Company careers | Direct employer provenance; India and remote compatibility per posting | Employer coverage only; link original; ensure selected boards are employer-verified |
| LinkedIn Jobs | [Job Posting API](https://learn.microsoft.com/en-us/linkedin/talent/job-postings/api/overview) is posting/partner, not public search; [User Agreement](https://www.linkedin.com/legal/user-agreement); relevant India search | Manual search; LinkedIn partner approval for any applicable licensed access; cost unknown |
| Indeed | [Job Sync](https://docs.indeed.com/job-sync-api) documentation fetch blocked; [legal](https://www.indeed.com/legal); JobSpy is not approved access | Manual search; pursue Indeed licensing only with approval; cost unknown |
| Glassdoor | [Terms](https://www.glassdoor.com/about/terms.htm); unofficial JobSpy implementation, no verified read grant | Manual search; provider permission for any feed |
| Naukri | [Terms](https://www.naukri.com/termsconditions) did not load reliably; India priority | Manual search; ask Info Edge about licensed listings before integration |
| Internshala | [Public internship search](https://internshala.com/internships/); no first-party aggregation grant found; high India relevance | Manual search; partnership inquiry only with approval |
| Foundit | [Official site](https://www.foundit.in/); feed/terms not independently verified; India search | Manual link; ask provider about read/redistribution rights |
| Cutshort | [Official site](https://cutshort.io/); feed/terms unconfirmed; India tech | Manual link / official employer ATS |
| Hirist | [Official site](https://www.hirist.tech/); feed/terms unconfirmed; India tech | Manual link / official employer ATS |
| Instahyre | [Official site](https://www.instahyre.com/); feed/terms unconfirmed; India tech | Manual link |
| iimjobs | [Official site](https://www.iimjobs.com/); feed/terms unconfirmed; lower technical internship priority | Manual link |
| Shine | [Official site](https://www.shine.com/); feed/terms unconfirmed; India general | Manual link |
| TimesJobs | [Official site](https://www.timesjobs.com/); feed/terms unconfirmed; India general | Manual link |
| Freshersworld | [Official site](https://www.freshersworld.com/); feed/terms unconfirmed; India early career | Manual link |
| YC Work at a Startup | [Official jobs directory](https://www.ycombinator.com/jobs), not a feed grant; useful startup discovery | Link out; independently verify employer careers, never label ATS imports as YC |
| Wellfound | [Terms](https://wellfound.com/terms); public startup browsing not permission to aggregate | Link out; independently verified employer coverage only |
| Welcome to the Jungle | [Official site](https://www.welcometothejungle.com/); read/redistribution unconfirmed; India relevance unmeasured | Manual link |
| Entrackr | [RSS](https://entrackr.com/rss), existing India funding evidence | Attribute headline/link only, no article republication |
| Inc42 | [RSS](https://inc42.com/feed/), existing India funding evidence | Same; one publisher feed, not four connections |
| YourStory | [RSS](https://yourstory.com/category/funding/feed), existing India funding evidence | Same; direct Astrobase article fetch returned 403 |
| Indian Startup News | [RSS](https://indianstartupnews.com/rss), existing India funding evidence | Same |

Pinned code evidence: JobSpy [LinkedIn code](https://github.com/Bunsly/JobSpy/blob/c1be997b61d6acefec8328f5f56c968ceef7e28a/jobspy/linkedin/__init__.py), [Indeed](https://github.com/Bunsly/JobSpy/blob/c1be997b61d6acefec8328f5f56c968ceef7e28a/jobspy/indeed/__init__.py), [Glassdoor](https://github.com/Bunsly/JobSpy/blob/c1be997b61d6acefec8328f5f56c968ceef7e28a/jobspy/glassdoor/__init__.py), [MIT](https://github.com/Bunsly/JobSpy/blob/c1be997b61d6acefec8328f5f56c968ceef7e28a/LICENSE): platform-specific scraping/internal interfaces, not authorized feeds; not live-run. SimplifyJobs [listing file](https://github.com/SimplifyJobs/Summer2026-Internships/blob/7dda9727d09d625175869feed0c869579b122935/.github/scripts/listings.json), [validation workflow](https://github.com/SimplifyJobs/Summer2026-Internships/blob/7dda9727d09d625175869feed0c869579b122935/.github/workflows/validate_listings.yml): curated data validated on contributions, not an ATS connector; GitHub license endpoint gave 404, no reuse assumed. No approved direct YC/Wellfound aggregator established. Confirm official restrictions and add remaining pinned examples only if verified, before activating anything.

## Audit baseline
- Read-only same transaction at `2026-11-30 09:25:34 UTC`: 4,171 unique active/open linkable catalogue rows; 4,171 active board sightings summed by source; 61 active/open title-signalled internships (whole-word), zero known future explicit deadlines, zero listings with live sightings on more than one source. These are different measures even where equal; historical screenshot counts cannot be reconciled without a historical snapshot. Capture fuller common-scope baseline and post-change counts incl. raw employment hints and comparable India/Bengaluru technical subsets; do not compare changed definitions without a like-for-like number.
- `Recommender.java` falls back to generic tokens and `RecommendationController.java` caps Discover at 50 ranked from 5,000 candidates. Deadlines separately scans up to 5,000 candidates and unions owner saves, which explains larger counts; do not describe it as exhaustive. Source reporting reuses scheduled windows as timestamps and groups RSS by kind. `Posting` hints are discarded at write time.
- Astrobase: [Inc42](https://inc42.com/buzz/coindcx-cofounders-astrobase-raises-75-mn-to-build-reusable-rockets/) and [TechCrunch founder interview](https://techcrunch.com/2026/11/29/indias-astrobase-raises-75m-to-build-spacex-style-reusable-rockets/) corroborate $75M Series A led by Peak XV. [YourStory](https://yourstory.com/2026/11/astrobase-space-technologies-raises-75m-series-a-led-by-peak-xv) direct verification blocked; matching headline alone isn't enough for historical mutation. Keep both records/citations until original evidence is independently confirmed; never silently delete historical data.

## Employer checks and decision

- [Freshworks careers](https://www.freshworks.com/company/careers/) links to [its SmartRecruiters board](https://careers.smartrecruiters.com/Freshworks). The documented company feed reported 30 India jobs, none with explicit intern, graduate, trainee, or campus titles.
- [Bosch India internships](https://www.bosch.in/careers/students-and-graduates/internships/) links to Bosch careers. Its SmartRecruiters tenant returned 707 India postings, but search results for `intern` included permanent full-time jobs; no internship count verified.
- [Sleek careers](https://sleek.com/careers/) redirects to its Workable board. The India location bucket counted 7 jobs, potentially overlapping other locations; no internship verified.
- [Razorpay careers](https://razorpay.com/jobs/) links to its already configured Greenhouse board. 17 of 21 open roles had an India city label; none explicitly titled intern or graduate.

No additional connector enabled: these checks establish how to reach employer listings, not redistribution permission or a verified increase in India internship coverage. Use the employer links in the meantime. The [Indeed publisher program](https://www.indeed.com/partners/network) is a potential licensed feed by arrangement; India inventory and cost are not confirmed. No provider was contacted.

The [pinned legacy JobSpy Naukri adapter](https://github.com/speedyapply/JobSpy/blob/a606f9cf077c34f6ce6cbfcc76238f57b3c20671/jobspy/naukri/__init__.py) is likewise platform-specific scraper code, not authorization. The four RSS feeds were already configured; publisher reuse permission is not established by a successful fetch, and some publishers restrict systematic collection or reuse. Do not expand or publicly republish them on the strength of this audit.
