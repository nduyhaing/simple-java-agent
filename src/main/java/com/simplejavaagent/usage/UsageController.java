package com.simplejavaagent.usage;

import java.util.List;

import com.simplejavaagent.usage.UsageRepository.Day;
import com.simplejavaagent.usage.UsageRepository.Total;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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

    @GetMapping("/api/admin/usage")
    Report report(@RequestParam(defaultValue = "30") @Min(1) @Max(365) int days) {
        return new Report(usage.byDay(days), usage.byAgent(days), usage.byAccount(days), usage.byModel(days));
    }
}
