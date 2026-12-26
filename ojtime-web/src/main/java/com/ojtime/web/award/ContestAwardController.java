package com.ojtime.web.award;

import com.ojtime.web.auth.AuthUtils;
import com.ojtime.web.common.ApiResult;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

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
    public ApiResult<List<OierAwardLookup.Award>> lookupAwards() {
        return ApiResult.ok(awards.lookupAwards());
    }

    @PostMapping("/lookup")
    public ApiResult<Integer> applyFromLookup(@RequestBody List<Long> recordIds) {
        return ApiResult.ok(awards.applyFromLookup(recordIds));
    }

    @GetMapping("/mine")
    public ApiResult<List<ContestAwardService.Application>> mine() {
        return ApiResult.ok(awards.mine());
    }


    @PutMapping("/{id}/display")
    public ApiResult<Void> display(@PathVariable long id, @RequestParam(required = false) Boolean displayed,
                                   @RequestParam(required = false) Boolean scoreDisplayed) {
        awards.display(id, displayed, scoreDisplayed);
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

    @GetMapping("/schools")
    public ApiResult<List<ContestAwardService.CampusSchoolsItem>> campusSchools() {
        return ApiResult.ok(awards.listEditableCampusSchools());
    }

    @PutMapping("/schools")
    public ApiResult<ContestAwardService.CampusSchoolsItem> updateCampusSchools(
            @RequestBody ContestAwardService.UpdateCampusSchoolsRequest req) {
        return ApiResult.ok(awards.updateCampusSchools(req));
    }
}
