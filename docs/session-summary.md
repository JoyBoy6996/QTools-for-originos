# Session report summary

The saved session header groups identity, measured FPS, performance metrics, and thermal/power metrics. The circular FPS badge is descriptive; no game cap is inferred from panel refresh or average FPS. A near-tier title describes the measured average only. The 5% low is highlighted when below 80% of the average. Missing metrics show a dash. Sampled min/max/jitter retain their 1s units, and legacy interval statistics retain their original definitions. The plotted minimum can differ from the 1s summary minimum because the timeline may use 250ms or compact buckets.

PNG and PDF redraw the recorded report in a matching dark, padded long-report layout. Both use the same native blocks and full primary graphs; the PDF is one tall vector page, and PNG uses adaptive resolution capped at approximately 12 megapixels. These are not literal screenshots of the interactive React Native view. Advanced metrics remain accessible in the app and raw JSON/CSV. No collector, session storage, or QPE changes are required.

Regression fixtures cover missing data, legacy and sampled statistics, coverage, battery average and insights. Actual Android render/export fidelity, font scaling, device memory use and CI compilation require verification.
