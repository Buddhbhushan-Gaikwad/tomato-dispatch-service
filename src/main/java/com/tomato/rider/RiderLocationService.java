package com.tomato.rider;

import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.GeoResult;
import org.springframework.data.geo.GeoResults;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
public class RiderLocationService {
	private static final String GEO_KEY = "tomato:riders:geo";
	private static final long DEFAULT_FRESHNESS_SECONDS = 60;

	private final StringRedisTemplate redis;
	private final long freshnessSeconds;
	private final Clock clock;

	public RiderLocationService(StringRedisTemplate redis,
			@Value("${tomato.location.freshness-seconds:60}") long freshnessSeconds, Clock clock) {
		this.redis = redis;
		this.freshnessSeconds = freshnessSeconds;
		this.clock = clock;
	}

	public void update(long riderId, double latitude, double longitude) {
		if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
				|| !Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
			throw new IllegalArgumentException("Invalid location");
		}
		String id = Long.toString(riderId);
		redis.opsForGeo().add(GEO_KEY, new Point(longitude, latitude), id);
		redis.opsForValue().set(freshnessKey(riderId), clock.instant().toString(),
				Duration.ofSeconds(freshnessSeconds));
	}

	public boolean isFresh(long riderId) {
		Instant lastSeen = lastSeen(riderId);
		if (lastSeen == null) return false;
		Duration age = Duration.between(lastSeen, clock.instant());
		return !age.isNegative() && age.compareTo(Duration.ofSeconds(freshnessSeconds)) < 0;
	}

	public Instant lastSeen(long riderId) {
		String value = redis.opsForValue().get(freshnessKey(riderId));
		return value == null ? null : Instant.parse(value);
	}

	public Location current(long riderId) {
		if (!isFresh(riderId)) return null;
		List<Point> points = redis.opsForGeo().position(GEO_KEY, Long.toString(riderId));
		if (points == null || points.isEmpty() || points.getFirst() == null) return null;
		Point point = points.getFirst();
		Instant seen = lastSeen(riderId);
		return seen == null ? null : new Location(point.getY(), point.getX(), seen);
	}

	public List<NearbyRider> nearby(double latitude, double longitude, double radiusKilometres) {
		GeoResults<RedisGeoCommands.GeoLocation<String>> results =
				redis.opsForGeo().radius(GEO_KEY,
						new Circle(new Point(longitude, latitude),
								new Distance(radiusKilometres, Metrics.KILOMETERS)),
						RedisGeoCommands.GeoRadiusCommandArgs.newGeoRadiusArgs()
								.includeDistance().sortAscending().limit(100));
		if (results == null) return List.of();
		List<NearbyRider> nearby = new ArrayList<>();
		for (GeoResult<RedisGeoCommands.GeoLocation<String>> result : results) {
			try {
				long riderId = Long.parseLong(result.getContent().getName());
				if (isFresh(riderId)) {
					nearby.add(new NearbyRider(riderId, result.getDistance().getValue()));
				}
			} catch (NumberFormatException ignored) {
				// Ignore malformed members without treating stale location data as valid.
			}
		}
		nearby.sort(Comparator.comparingDouble(NearbyRider::distanceKilometres)
				.thenComparingLong(NearbyRider::riderId));
		return nearby;
	}

	private String freshnessKey(long riderId) {
		return "tomato:rider:last-seen:" + riderId;
	}

	public record NearbyRider(long riderId, double distanceKilometres) {}
	public record Location(double latitude, double longitude, Instant lastSeen) {}
}
