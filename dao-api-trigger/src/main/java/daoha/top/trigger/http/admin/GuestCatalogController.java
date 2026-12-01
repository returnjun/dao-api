package daoha.top.trigger.http.admin;

import daoha.top.api.IDashboardService;
import daoha.top.api.dto.GuestModelDTO;
import daoha.top.api.response.Response;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class GuestCatalogController {

    private final IDashboardService dashboard;

    public GuestCatalogController(IDashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping("/api/v1/guest/models")
    public Response<List<GuestModelDTO>> models() {
        return Response.success(dashboard.guestModels());
    }
}
