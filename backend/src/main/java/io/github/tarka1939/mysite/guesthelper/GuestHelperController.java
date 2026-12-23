package io.github.tarka1939.mysite.guesthelper;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/guest-helper/questions")
@ConditionalOnGuestHelperEnabled
public class GuestHelperController {

    private final GuestHelperService helper;

    public GuestHelperController(GuestHelperService helper) {
        this.helper = helper;
    }

    @PostMapping
    public GuestAnswer ask(@Valid @RequestBody GuestQuestion question, HttpServletRequest request) {
        return helper.answer(question.question(), request);
    }
}
