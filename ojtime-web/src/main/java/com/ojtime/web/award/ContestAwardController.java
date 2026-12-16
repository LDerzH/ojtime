package com.ojtime.web.award;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/api/contest-awards")
public class ContestAwardController {
    private final ContestAwardService awards;

    public ContestAwardController(ContestAwardService awards) {
        this.awards = awards;
    }

    @GetMapping("/users/{userId}")
    public ApiResult<List<ContestAwardService.PublicAward>> profile(@PathVariable long userId) {
        AuthUtils.requireUser();
        return ApiResult.ok(awards.publicAwards(userId));
    }

    @GetMapping("/lookup")
    public ApiResult<List<OierAwardLookup.Candidate>> lookup() {
        return ApiResult.ok(awards.lookupCandidates());
    }

    @GetMapping("/lookup/{uid}")
    public ApiResult<List<OierAwardLookup.Award>> lookupAwards(@PathVariable long uid) {
        return ApiResult.ok(awards.lookupAwards(uid));
    }

    @PostMapping("/lookup/{uid}")
    public ApiResult<Integer> applyFromLookup(@PathVariable long uid, @RequestBody List<Long> recordIds) {
        return ApiResult.ok(awards.applyFromLookup(uid, recordIds));
    }

    @GetMapping("/mine")
    public ApiResult<List<ContestAwardService.Application>> mine() {
        return ApiResult.ok(awards.mine());
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<Void> apply(@RequestParam String competition, @RequestParam int year,
                                 @RequestParam BigDecimal score, @RequestParam String prize,
                                 @RequestParam String certificateNumber,
                                 @RequestParam(required = false) String proofUrl,
                                 @RequestParam(required = false) MultipartFile proof) throws IOException {
        awards.apply(competition, year, score, certificateNumber, prize, proofUrl, proof);
        return ApiResult.ok(null);
    }

    @PutMapping("/{id}/display")
    public ApiResult<Void> display(@PathVariable long id, @RequestParam boolean displayed) {
        awards.display(id, displayed);
        return ApiResult.ok(null);
    }

    @GetMapping("/review")
    public ApiResult<ContestAwardService.Page> queue(@RequestParam(defaultValue = "pending") String status,
                                                     @RequestParam(defaultValue = "1") int page) {
        return ApiResult.ok(awards.queue(status, page));
    }

    @PutMapping("/review/{id}")
    public ApiResult<Void> correct(@PathVariable long id, @RequestParam String competition,
                                   @RequestParam int year, @RequestParam BigDecimal score,
                                   @RequestParam String certificateNumber, @RequestParam String prize,
                                   @RequestParam(required = false) String proofUrl) {
        awards.correct(id, competition, year, score, certificateNumber, prize, proofUrl);
        return ApiResult.ok(null);
    }

    @PostMapping("/review/{id}")
    public ApiResult<Void> review(@PathVariable long id, @RequestParam String decision,
                                  @RequestParam(required = false) String reason) {
        awards.review(id, decision, reason);
        return ApiResult.ok(null);
    }

    @GetMapping("/{id}/proof")
    public ResponseEntity<byte[]> proof(@PathVariable long id, @RequestParam(defaultValue = "false") boolean reviewing) {
        ContestAwardService.Proof proof = awards.proof(id, reviewing);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=award-proof." + proof.kind())
                .header("X-Content-Type-Options", "nosniff")
                .body(proof.bytes());
    }
}
