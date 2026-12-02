export interface DashboardDailyStat {
  date: string;
  label: string;
  count: number;
  revenue: number;
  heightPercent: number;
}

export interface DashboardTopService {
  name: string;
  count: number;
  revenue: number;
}

export interface DashboardStats {
  totalAppointments: number;
  pendingCount: number;
  confirmedCount: number;
  completedCount: number;
  cancelledCount: number;
  totalRevenue: number;
  estimatedRevenue: number;
  activeBranchesCount: number;
  activeServicesCount: number;
  todayAppointments: any[];
  pendingAppointments: any[];
  last7DaysStats: DashboardDailyStat[];
  topServices: DashboardTopService[];
}
