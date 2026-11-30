package com.postoffice.agent.service;

import com.postoffice.agent.dto.dashboard.DashboardResponse;

public interface DashboardService {

    DashboardResponse getAdminDashboard();

    DashboardResponse getAgentDashboard();
}