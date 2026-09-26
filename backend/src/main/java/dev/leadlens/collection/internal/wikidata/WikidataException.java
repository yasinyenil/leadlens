package dev.leadlens.collection.internal.wikidata;

/** The run cannot query Wikidata: no term, no usable region, or the service refused. */
class WikidataException extends RuntimeException {

    WikidataException(String message) {
        super(message);
    }
}
