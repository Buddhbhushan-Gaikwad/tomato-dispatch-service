package com.tomato.rider;

import com.tomato.rider.entity.Rider;
import com.tomato.rider.repository.RiderRepository;
import com.tomato.user.entity.AccountCredential;
import com.tomato.user.service.AccountProvisioningService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/riders")
public class RiderApplicationController {
	private final AccountProvisioningService accounts;
	private final RiderRepository riders;

	public RiderApplicationController(AccountProvisioningService accounts, RiderRepository riders) {
		this.accounts = accounts;
		this.riders = riders;
	}

	@PostMapping("/applications")
	@ResponseStatus(HttpStatus.CREATED)
	@Transactional
	public RiderApplicationResponse applyForRider(@Valid @RequestBody RiderApplicationRequest request) {
		AccountCredential credential = accounts.create(request.email(), "RIDER_APPLICANT", request.password(),
				request.name(), request.phone());
		credential.setEnabled(false);
		Rider rider = riders.save(new Rider(credential.getActor(), 1, false, false));
		return new RiderApplicationResponse(rider.getId(), "PENDING");
	}

	public record RiderApplicationRequest(
			@NotBlank @Size(max = 200) String name,
			@NotBlank @Email @Size(max = 254) String email,
			@NotBlank @Size(min = 12, max = 200) String password,
			@NotBlank @Size(min = 7, max = 40) String phone) {}

	public record RiderApplicationResponse(Long riderId, String status) {}
}
