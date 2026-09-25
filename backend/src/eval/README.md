# Extraction eval set (S1-08)

Twenty German Impressum pages and what an extractor should read out of them. Run it with:

    ./gradlew extractionEval

It needs a running Ollama, so it is never part of `check` or CI (CLAUDE.md).

## Why the pages are synthetic

docs/13 asks for twenty *real* Impressum pages. These are modelled on real ones - every layout here is one that
actually occurs, from the `dl/dt/dd` list to the one-paragraph footer blob to the all-caps page - but the companies
and the people are invented.

A German Impressum names its managing directors, and that is personal data about identifiable people. Committing
twenty real ones into a public repository would publish those names for a purpose the people never heard of, which
is exactly what docs/12 says this project does not do. The format diversity is what the eval measures, and that
survives the substitution intact.

Everything that can be real is real: the postal codes exist, the VAT identification numbers pass the checksum, and
the register courts are the ones that keep the register for that town.

## Scoring

Scalar fields (legal name, street, postal code, city, register court, register number, VAT id) are compared exactly
after lowercasing and collapsing whitespace. List fields (managing directors, phones, emails) are scored by recall:
every expected value must be found. Extra values are not counted as errors, because a page that prints a fax number
next to the phone number is not an extraction mistake.
