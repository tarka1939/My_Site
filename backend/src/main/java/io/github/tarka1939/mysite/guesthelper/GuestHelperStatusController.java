package io.github.tarka1939.mysite.guesthelper;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the site whether to show the question box. The one bean here that exists while the feature
 * is off: the landing page asks on every visit, and a 404 there would put an error in each visitor's
 * console.
 */
@RestController
@RequestMapping("/api/v1/guest-helper")
public class GuestHelperStatusController {

    private final ObjectProvider<GuestHelperService> helper;

    public GuestHelperStatusController(ObjectProvider<GuestHelperService> helper) {
        this.helper = helper;
    }

    @GetMapping
    public GuestHelperStatus getStatus() {
        GuestHelperService service = helper.getIfAvailable();
        return new GuestHelperStatus(service != null && service.isAvailable());
    }
}
