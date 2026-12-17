# Fieldkit AI

A notebook for questions you want to answer on your own phone.

Start with the words you saved. Find the original passage even without a model. When local inference arrives, you should be able to check an answer against that same passage.

## Follow the build

- [Open work](https://github.com/bth0mp/fieldkit-mobile/issues) defines what each feature must do.
- [Pull requests](https://github.com/bth0mp/fieldkit-mobile/pulls) show the changes and verification evidence.
- [Merged work](https://github.com/bth0mp/fieldkit-mobile/pulls?q=is%3Apr+is%3Amerged) records what reached `main`.

## Development rules

Write the application and artwork from scratch. Do not import previous application sources, history, content or assets. Standard tooling and independently selected libraries must have a known origin and license. Keep the search and evidence rules independent of platform APIs. Android is the first client.

Use one feature branch per reviewable change. Test with synthetic data. Never commit private notebooks, credentials, signing materials, model weights, phone captures or build outputs. Merge by pull request after approval, preserving the review history. A merge is not a release.
