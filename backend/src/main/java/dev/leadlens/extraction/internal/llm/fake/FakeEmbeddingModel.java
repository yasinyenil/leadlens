package dev.leadlens.extraction.internal.llm.fake;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.CRC32;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

/**
 * Deterministic hash embeddings: the same text always yields the same unit vector, and similar texts are not
 * meaningfully similar. Good enough to exercise storage, indexes and kNN plumbing without Ollama.
 *
 * <p>The dimension must stay 768, because that is what the {@code vector(768)} column expects (docs/07).
 */
public class FakeEmbeddingModel implements EmbeddingModel {

    private final int dimensions;

    public FakeEmbeddingModel(int dimensions) {
        this.dimensions = dimensions;
    }

    @Override
    public float[] embed(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        float[] vector = new float[dimensions];
        double sumOfSquares = 0;
        for (int i = 0; i < dimensions; i++) {
            CRC32 crc = new CRC32();
            crc.update(bytes);
            crc.update(i);
            // map the checksum into [-1, 1)
            float value = (float) ((crc.getValue() % 2_000_000L) / 1_000_000.0 - 1.0);
            vector[i] = value;
            sumOfSquares += (double) value * value;
        }
        double norm = Math.sqrt(sumOfSquares);
        if (norm > 0) {
            for (int i = 0; i < dimensions; i++) {
                vector[i] = (float) (vector[i] / norm);
            }
        }
        return vector;
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> embeddings = new java.util.ArrayList<>();
        List<String> instructions = request.getInstructions();
        for (int i = 0; i < instructions.size(); i++) {
            embeddings.add(new Embedding(embed(instructions.get(i)), i));
        }
        return new EmbeddingResponse(embeddings);
    }

    @Override
    public int dimensions() {
        return dimensions;
    }
}
