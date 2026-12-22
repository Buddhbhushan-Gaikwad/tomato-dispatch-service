package com.tomato.tracking;

import java.math.BigDecimal;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.tomato.order.entity.OrderStatus;

@Component
public class EtaEstimator {
	private final double averageSpeedKmh;
	private final double roadDistanceFactor;
	private final int pickupBufferMinutes;

	public EtaEstimator(
			@Value("${tomato.tracking.average-speed-kmh:25}") double averageSpeedKmh,
			@Value("${tomato.tracking.road-distance-factor:1.3}") double roadDistanceFactor,
			@Value("${tomato.tracking.pickup-buffer-minutes:3}") int pickupBufferMinutes) {
		if (!Double.isFinite(averageSpeedKmh) || averageSpeedKmh <= 0
				|| !Double.isFinite(roadDistanceFactor) || roadDistanceFactor < 1
				|| pickupBufferMinutes < 0) {
			throw new IllegalArgumentException("Invalid ETA estimate configuration");
		}
		this.averageSpeedKmh = averageSpeedKmh;
		this.roadDistanceFactor = roadDistanceFactor;
		this.pickupBufferMinutes = pickupBufferMinutes;
	}

	public Estimate estimate(OrderStatus status, double riderLatitude, double riderLongitude,
			BigDecimal pickupLatitude, BigDecimal pickupLongitude,
			BigDecimal deliveryLatitude, BigDecimal deliveryLongitude) {
		if (status != OrderStatus.READY && status != OrderStatus.PICKED_UP
				|| pickupLatitude == null || pickupLongitude == null
				|| deliveryLatitude == null || deliveryLongitude == null) {
			return null;
		}

		double toPickupKm = distanceKm(riderLatitude, riderLongitude,
				pickupLatitude.doubleValue(), pickupLongitude.doubleValue());
		double pickupToDeliveryKm = distanceKm(pickupLatitude.doubleValue(), pickupLongitude.doubleValue(),
				deliveryLatitude.doubleValue(), deliveryLongitude.doubleValue());
		double distanceToNextStopKm;
		double estimatedRoadDistanceKm;
		int bufferMinutes;
		if (status == OrderStatus.READY) {
			distanceToNextStopKm = toPickupKm;
			estimatedRoadDistanceKm = (toPickupKm + pickupToDeliveryKm) * roadDistanceFactor;
			bufferMinutes = pickupBufferMinutes;
		} else {
			distanceToNextStopKm = distanceKm(riderLatitude, riderLongitude,
					deliveryLatitude.doubleValue(), deliveryLongitude.doubleValue());
			estimatedRoadDistanceKm = distanceToNextStopKm * roadDistanceFactor;
			bufferMinutes = 0;
		}

		int etaMinutes = Math.max(1,
				(int) Math.ceil(estimatedRoadDistanceKm / averageSpeedKmh * 60 + bufferMinutes));
		return new Estimate(round(distanceToNextStopKm), round(estimatedRoadDistanceKm),
				etaMinutes, "STRAIGHT_LINE_WITH_DETOUR_FACTOR_AND_AVERAGE_SPEED");
	}

	public static double distanceKm(double latitude1, double longitude1,
			double latitude2, double longitude2) {
		double lat1 = Math.toRadians(latitude1);
		double lat2 = Math.toRadians(latitude2);
		double deltaLat = lat2 - lat1;
		double deltaLng = Math.toRadians(longitude2 - longitude1);
		double haversine = Math.pow(Math.sin(deltaLat / 2), 2)
				+ Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(deltaLng / 2), 2);
		haversine = Math.max(0, Math.min(1, haversine));
		return 6371.0088 * 2 * Math.atan2(Math.sqrt(haversine), Math.sqrt(1 - haversine));
	}

	private double round(double value) {
		return Math.round(value * 100.0) / 100.0;
	}

	public record Estimate(double distanceToNextStopKm,
			double estimatedRoadDistanceKm, int etaMinutes, String basis) {}
}
