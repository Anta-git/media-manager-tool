package tools.anta.photos.jobs;

import java.time.OffsetDateTime;

public record Job(long id, String type, String argument, String state, String message, int done, int total,
                  int attempts, OffsetDateTime createdAt, OffsetDateTime finishedAt) {
}
