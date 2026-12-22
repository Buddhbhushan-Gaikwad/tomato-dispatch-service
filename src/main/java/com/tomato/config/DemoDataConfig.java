package com.tomato.config;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.tomato.menu.entity.MenuItem;
import com.tomato.menu.repository.MenuItemRepository;
import com.tomato.restaurant.entity.Restaurant;
import com.tomato.restaurant.repository.RestaurantRepository;
import com.tomato.rider.entity.Rider;
import com.tomato.rider.RiderLocationService;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.entity.ActorIdentity;
import com.tomato.user.entity.Customer;
import com.tomato.user.repository.AccountCredentialRepository;
import com.tomato.user.repository.ActorIdentityRepository;
import com.tomato.user.repository.CustomerRepository;

@Component
@Profile("local")
public class DemoDataConfig implements ApplicationRunner {
	private final ActorIdentityRepository actors;
	private final AccountCredentialRepository credentials;
	private final CustomerRepository customers;
	private final RestaurantRepository restaurants;
	private final MenuItemRepository menuItems;
	private final RiderRepository riders;
	private final PasswordEncoder passwordEncoder;
	private final RiderLocationService riderLocations;
	private final String demoPassword;

	public DemoDataConfig(ActorIdentityRepository actors, AccountCredentialRepository credentials,
			CustomerRepository customers, RestaurantRepository restaurants, MenuItemRepository menuItems,
			RiderRepository riders, PasswordEncoder passwordEncoder, RiderLocationService riderLocations,
			@Value("${tomato.demo.password:TomatoLocal123!}") String demoPassword) {
		this.actors = actors;
		this.credentials = credentials;
		this.customers = customers;
		this.restaurants = restaurants;
		this.menuItems = menuItems;
		this.riders = riders;
		this.passwordEncoder = passwordEncoder;
		this.riderLocations = riderLocations;
		this.demoPassword = demoPassword;
	}

	@Override
	@Transactional
	public void run(ApplicationArguments args) {
		seedCustomer("customer-demo@example.test");
		seedCustomer("customer-two@example.test");
		seedCustomer("customer-three@example.test");

		Restaurant demoKitchen = seedRestaurant("restaurant-demo@example.test", "Demo Kitchen",
				"Demo Kitchen, Near Ambedkar Chowk, Latur, Maharashtra",
				new BigDecimal("18.408800"), new BigDecimal("76.560400"));
		seedMenu(demoKitchen, List.of(
				new Item("Veg Burger", "120.00"), new Item("Paneer Burger", "160.00"),
				new Item("French Fries", "90.00"), new Item("Veg Pizza", "220.00"),
				new Item("Paneer Pizza", "280.00"), new Item("Cold Coffee", "100.00")));

		Restaurant meals = seedRestaurant("maharashtrian-demo@example.test", "Maharashtrian Meals",
				"Maharashtrian Meals, Near Gandhi Chowk, Latur, Maharashtra",
				new BigDecimal("18.410000"), new BigDecimal("76.562000"));
		seedMenu(meals, List.of(
				new Item("Veg Thali", "150.00"), new Item("Paneer Thali", "190.00"),
				new Item("Misal Pav", "90.00"), new Item("Poha", "50.00"),
				new Item("Vada Pav", "35.00"), new Item("Buttermilk", "30.00")));

		seedRider("rider-demo@example.test", 3, 18.4088, 76.5604);
		seedRider("rider-two@example.test", 2, 18.4100, 76.5620);
		seedRider("rider-three@example.test", 2, 18.4060, 76.5580);
		seedAccount("admin-demo@example.test", "ADMIN");
		seedAccount("support-demo@example.test", "SUPPORT_AGENT");
	}

	private void seedCustomer(String username) {
		ActorIdentity actor = actor(username);
		customers.findById(actor.getId()).orElseGet(() -> customers.save(new Customer(actor)));
		seedCredential(actor, username, "CUSTOMER");
	}

	private Restaurant seedRestaurant(String username, String name, String address,
			BigDecimal latitude, BigDecimal longitude) {
		ActorIdentity actor = actor(username);
		Restaurant restaurant = restaurants.findById(actor.getId()).orElse(null);
		if (restaurant == null) {
			restaurant = restaurants.save(new Restaurant(actor, name, null, address, latitude, longitude, true));
		} else {
			restaurant.setLocationIfMissing(latitude, longitude);
			restaurant.setAddressIfMissing(address);
		}
		seedCredential(actor, username, "RESTAURANT");
		return restaurant;
	}

	private void seedRider(String username, int capacity, double latitude, double longitude) {
		ActorIdentity actor = actor(username);
		Rider rider = riders.findById(actor.getId())
				.orElseGet(() -> riders.save(new Rider(actor, capacity, true, true)));
		seedCredential(actor, username, "RIDER");
		riderLocations.update(rider.getId(), latitude, longitude);
	}

	private void seedMenu(Restaurant restaurant, List<Item> items) {
		for (Item item : items) {
			if (!menuItems.existsByRestaurantIdAndNameIgnoreCase(restaurant.getId(), item.name())) {
				menuItems.save(new MenuItem(restaurant, item.name(),
						new BigDecimal(item.price()), true));
			}
		}
	}

	private ActorIdentity actor(String username) {
		return actors.findBySubject(username).orElseGet(() -> actors.save(new ActorIdentity(username)));
	}

	private void seedAccount(String username, String role) {
		seedCredential(actor(username), username, role);
	}

	private void seedCredential(ActorIdentity actor, String username, String role) {
		if (credentials.findByUsernameIgnoreCase(username).isEmpty()) {
			credentials.save(new AccountCredential(actor, username,
					passwordEncoder.encode(demoPassword), role));
		}
	}

	private record Item(String name, String price) {}
}
