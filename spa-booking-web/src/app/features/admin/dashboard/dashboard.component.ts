import { Component, OnInit, ChangeDetectorRef } from '@angular/core';
import { CommonModule } from '@angular/common';
import { RouterModule } from '@angular/router';
import { AppointmentService } from '../../../core/services/appointment.service';
import { DashboardService } from '../../../core/services/dashboard.service';
import { DashboardDailyStat, DashboardTopService } from '../../../core/models/dashboard.model';
import { toLocalDateString } from '../../../core/utils/date.util';

@Component({
  selector: 'app-dashboard',
  standalone: true,
  imports: [CommonModule, RouterModule],
  templateUrl: './dashboard.component.html',
})
export class DashboardComponent implements OnInit {
  isLoading = true;
  todayStr = '';

  // Các trường giữ nguyên tên để dashboard.component.html không cần sửa
  totalRevenue = 0;
  estimatedRevenue = 0;
  totalAppointments = 0;
  pendingCount = 0;
  confirmedCount = 0;
  completedCount = 0;
  cancelledCount = 0;
  activeBranchesCount = 0;
  activeServicesCount = 0;

  todayAppointments: any[] = [];
  pendingAppointments: any[] = [];
  topServices: DashboardTopService[] = [];
  last7DaysStats: DashboardDailyStat[] = [];

  constructor(
    private appointmentService: AppointmentService,
    private dashboardService: DashboardService,
    private cdr: ChangeDetectorRef,
  ) {}

  ngOnInit(): void {
    this.todayStr = toLocalDateString();
    this.loadDashboardData();
  }

  /** Toàn bộ số liệu do backend tính bằng GROUP BY, không còn tải 500 lịch về trình duyệt. */
  loadDashboardData(): void {
    this.isLoading = true;

    this.dashboardService.getStats().subscribe({
      next: (s) => {
        this.totalRevenue = Number(s.totalRevenue || 0);
        this.estimatedRevenue = Number(s.estimatedRevenue || 0);
        this.totalAppointments = s.totalAppointments;
        this.pendingCount = s.pendingCount;
        this.confirmedCount = s.confirmedCount;
        this.completedCount = s.completedCount;
        this.cancelledCount = s.cancelledCount;
        this.activeBranchesCount = s.activeBranchesCount;
        this.activeServicesCount = s.activeServicesCount;
        this.todayAppointments = s.todayAppointments || [];
        this.pendingAppointments = s.pendingAppointments || [];
        this.topServices = s.topServices || [];
        this.last7DaysStats = s.last7DaysStats || [];

        this.isLoading = false;
        this.cdr.detectChanges();
      },
      error: (err) => {
        console.error('Lỗi tải dữ liệu tổng quan:', err);
        this.isLoading = false;
        this.cdr.detectChanges();
      },
    });
  }

  quickConfirm(appointment: any): void {
    this.appointmentService.updateStatus(appointment.id, 'CONFIRMED').subscribe({
      next: () => this.loadDashboardData(),
      error: (err) => alert(err?.error?.message || 'Không thể xác nhận lịch hẹn!'),
    });
  }

  getPercentage(count: number): number {
    if (this.totalAppointments === 0) return 0;
    return Math.round((count / this.totalAppointments) * 100);
  }

  getStatusBadge(status: string): { text: string; classes: string } {
    switch (status) {
      case 'PENDING':
        return {
          text: 'Chờ xác nhận',
          classes: 'bg-amber-500/15 text-amber-400 border-amber-500/30',
        };
      case 'CONFIRMED':
        return { text: 'Đã xác nhận', classes: 'bg-sky-500/15 text-sky-400 border-sky-500/30' };
      case 'COMPLETED':
        return {
          text: 'Hoàn thành',
          classes: 'bg-emerald-500/15 text-emerald-400 border-emerald-500/30',
        };
      case 'CANCELLED':
        return { text: 'Đã hủy', classes: 'bg-rose-500/15 text-rose-400 border-rose-500/30' };
      default:
        return { text: status, classes: 'bg-slate-700 text-slate-300 border-slate-600' };
    }
  }
}
