package com.ojtime.web.studio;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Thin read-only proxy for proprietary Studio Contest SDK assets hosted on ojtime-studio-engine. */
@RestController
@RequestMapping("/api/studio/sdk")
public class StudioSdkController {
    private final StudioService studioService;

    public StudioSdkController(StudioService studioService) {
        this.studioService = studioService;
    }

    @GetMapping("/{asset}")
    public ResponseEntity<byte[]> asset(@PathVariable String asset) {
        return studioService.proxySdkAsset(asset);
    }
}
