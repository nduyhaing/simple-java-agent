package com.simplejavaagent.usage;

import java.time.LocalDate;
import java.util.List;

import com.simplejavaagent.usage.UsageRepository.Day;
import com.simplejavaagent.usage.UsageRepository.Total;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
class UsageController {

    record Report(List<Day> days, List<Total> agents, List<Total> accounts, List<Total> models) {
    }

    private final UsageRepository usage;

    UsageController(UsageRepository usage) {
        this.usage = usage;
    }

    /** @param zone name of the time zone that decides when a day begins */
    @GetMapping("/api/admin/usage")
    Report report(@RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "UTC") String zone) {
        Period period = Period.of(from, to, zone);
        return new Report(usage.byDay(period), usage.byAgent(period), usage.byAccount(period), usage.byModel(period));
    }
}
