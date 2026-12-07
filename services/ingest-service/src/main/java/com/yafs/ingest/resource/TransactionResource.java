package com.yafs.ingest.resource;

import com.yafs.ingest.domain.service.IngestionService;
import com.yafs.ingest.parsing.CsvValidationException;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.smallrye.common.annotation.Blocking;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.Map;

/** Exposes the CSV transaction import and a service health endpoint. */
@Path("/api/v1/transactions")
@Produces(MediaType.APPLICATION_JSON)
public class TransactionResource {
    private final IngestionService ingestionService;

    @Inject
    public TransactionResource(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    /**
     * Imports an export for the selected bank profile.
     *
     * @param userId the required owner header
     * @param format the bank profile
     * @param csv the UTF-8 request body
     * @return the import result, a validation error, or a Kafka publication failure
     */
    @POST
    @Path("/import")
    @Consumes(MediaType.TEXT_PLAIN)
    @Blocking
    public Response importTransactions(@HeaderParam("X-User-Id") String userId,
                                       @QueryParam("format") String format, byte[] csv) {
        try {
            var result = ingestionService.ingestCsv(userId, format, csv);
            return Response.status(result.successful() ? Response.Status.OK : Response.Status.SERVICE_UNAVAILABLE)
                    .entity(result).build();
        } catch (CsvValidationException e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(new ValidationError("invalid_csv", e.getMessage(), e.line(), 0))
                    .build();
        }
    }

    @GET
    @Path("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP");
    }

    @RegisterForReflection
    public record ValidationError(String status, String message, Integer line, int confirmed) {}
}
