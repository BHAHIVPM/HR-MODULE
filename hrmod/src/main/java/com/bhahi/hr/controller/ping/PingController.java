package com.bhahi.hr.controller.ping;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Open endpoint used only to wake this service on free hosting (Render sleeps after 15 idle minutes).
 */
@RestController
public class PingController {

    @GetMapping("/ping")
    public String ping() {
        return "ok";
    }
}