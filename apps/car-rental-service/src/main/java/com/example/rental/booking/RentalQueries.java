package com.example.rental.booking;

import static org.springframework.data.mongodb.core.aggregation.Aggregation.group;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.match;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.newAggregation;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.project;
import static org.springframework.data.mongodb.core.aggregation.Aggregation.sort;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;

import org.bson.Document;
import org.bson.types.Decimal128;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Component;

import com.mongodb.client.result.UpdateResult;

/**
 * Operations that derived repository methods cannot express: an aggregation
 * pipeline and a conditional state transition.
 */
@Component
public class RentalQueries {

    private final MongoTemplate mongoTemplate;

    public RentalQueries(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    /** $match -> $group -> $project -> $sort, as built step by step in Lab 11b. */
    public List<CategoryStatistics> statisticsByCategory() {
        Aggregation pipeline = newAggregation(
                match(Criteria.where("status").in("ACTIVE", "RETURNED")),
                group("vehicle.category")
                        .count().as("rentalCount")
                        .sum("period.days").as("totalDays")
                        .sum("price.total").as("revenue")
                        .avg("price.daily_rate").as("averageDailyRate"),
                project("rentalCount", "totalDays", "revenue", "averageDailyRate")
                        .and("_id").as("category"),
                sort(Sort.Direction.ASC, "category"));
        return mongoTemplate.aggregate(pipeline, "rentals", Document.class)
                .getMappedResults().stream()
                .map(RentalQueries::toStatistics)
                .toList();
    }

    /**
     * ACTIVE -> RETURNED only if the rental is still ACTIVE. The filter makes a
     * second return a no-op (matchedCount = 0) instead of a second transition.
     */
    public boolean markReturned(String rentalId, Instant when) {
        UpdateResult result = mongoTemplate.updateFirst(
                Query.query(Criteria.where("rentalId").is(rentalId).and("status").is("ACTIVE")),
                new Update().set("status", "RETURNED").set("returnedAt", when).inc("version", 1),
                Rental.class);
        return result.getModifiedCount() == 1;
    }

    private static CategoryStatistics toStatistics(Document document) {
        return new CategoryStatistics(
                document.getString("category"),
                ((Number) document.get("rentalCount")).longValue(),
                ((Number) document.get("totalDays")).longValue(),
                toDecimal(document.get("revenue")),
                toDecimal(document.get("averageDailyRate")));
    }

    private static BigDecimal toDecimal(Object value) {
        if (value instanceof Decimal128 decimal) {
            return decimal.bigDecimalValue().setScale(2, RoundingMode.HALF_UP);
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.ZERO.setScale(2);
    }
}
