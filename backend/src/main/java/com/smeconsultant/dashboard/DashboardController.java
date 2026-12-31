package com.smeconsultant.dashboard;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 数据看板接口（口径见 docs/01-看板口径说明.md；与智能体 funnel_stats 工具共用 DashboardService）。
 */
@RestController
public class DashboardController {

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/api/dashboard/funnel")
    public Map<String, Object> funnel(@RequestParam(required = false) String start,
                                      @RequestParam(required = false) String end,
                                      @RequestParam(required = false) String type,
                                      @RequestParam(required = false) List<String> regions) {
        return dashboard.funnel(start, end, type, regions);
    }

    @GetMapping("/api/dashboard/levels")
    public Map<String, Object> levels(@RequestParam(required = false) String start,
                                      @RequestParam(required = false) String end,
                                      @RequestParam(required = false) String type,
                                      @RequestParam(required = false) List<String> regions) {
        return dashboard.levels(start, end, type, regions);
    }

    @GetMapping("/api/dashboard/trend")
    public Map<String, Object> trend(@RequestParam(required = false) String start,
                                     @RequestParam(required = false) String end,
                                     @RequestParam(required = false) String type,
                                     @RequestParam(required = false) List<String> regions) {
        return dashboard.trend(start, end, type, regions);
    }

    @GetMapping("/api/dashboard/cycle")
    public Map<String, Object> cycle(@RequestParam(required = false) String start,
                                     @RequestParam(required = false) String end,
                                     @RequestParam(required = false) String type,
                                     @RequestParam(required = false) List<String> regions) {
        return dashboard.cycle(start, end, type, regions);
    }
}
