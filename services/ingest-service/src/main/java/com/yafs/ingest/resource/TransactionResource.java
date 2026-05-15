package com.yafs.ingest.resource;

import com.yafs.ingest.domain.service.IngestionService;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.jboss.logging.Logger;

@Path("/api/v1/transactions")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
public class TransactionResource {

    private static final Logger LOG = Logger.getLogger(TransactionResource.class);

    @Inject
    IngestionService ingestionService;

    @POST
    @Path("/import")
    @Consumes(MediaType.TEXT_PLAIN)
    public Response importTransactions(String csvContent) {
        try {
            LOG.info("Received CSV import request");
            int count = ingestionService.ingestCsv(csvContent);
            return Response.ok()
                    .entity("{\"status\":\"success\",\"imported\":" + count + "}")
                    .build();
        } catch (Exception e) {
            LOG.errorf("Import failed: %s", e.getMessage());
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity("{\"status\":\"error\",\"message\":\"" + e.getMessage() + "\"}")
                    .build();
        }
    }

    @GET
    @Path("/health")
    public Response health() {
        return Response.ok()
                .entity("{\"status\":\"UP\"}")
                .build();
    }
}