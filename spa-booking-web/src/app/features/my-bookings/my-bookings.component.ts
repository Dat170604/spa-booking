import { Component, OnInit, ChangeDetectorRef } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { AppointmentService } from '../../core/services/appointment.service';
import { AvailabilityService } from '../../core/services/availability.service';
import { AvailableSlot } from '../../core/models/availability.model';
import { toLocalDateString } from '../../core/utils/date.util';

@Component({
  selector: 'app-my-bookings',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule],
  templateUrl: './my-bookings.component.html',
})
export class MyBookingsComponent implements OnInit {
  bookings: any[] = [];
  filteredBookings: any[] = [];
  selectedStatus = '';
  isLoading = false;

  statusTabs = [
    { key: '', label: 'Tất cả' },
    { key: 'PENDING', label: 'Chờ xác nhận' },
    { key: 'CONFIRMED', label: 'Đã xác nhận' },
    { key: 'COMPLETED', label: 'Hoàn thành' },
    { key: 'CANCELLED', label: 'Đã hủy' },
  ];

  // ===== Đổi lịch =====
  isRescheduleOpen = false;
  reschedulingItem: any = null;
  rescheduleDate = '';
  rescheduleTime = '';
  rescheduleSlots: string[] = [];
  rescheduleError = '';
  isRescheduling = false;
  isLoadingSlots = false;
  minDate = toLocalDateString();
  private slotMap = new Map<string, AvailableSlot>();

  constructor(
    private appointmentService: AppointmentService,
    private availabilityService: AvailabilityService,
    private cdr: ChangeDetectorRef,
  ) {}

  ngOnInit(): void {
    this.loadMyBookings();
  }

  loadMyBookings(): void {
    this.isLoading = true;
    this.appointmentService.getMyAppointments(0, 50).subscribe({
      next: (res: any) => {
        this.bookings = res?.content || (Array.isArray(res) ? res : []);
        this.applyFilter();
        this.isLoading = false;
        this.cdr.detectChanges();
      },
      error: (err) => {
        console.error('Lỗi tải danh sách lịch hẹn:', err);
        this.isLoading = false;
        this.cdr.detectChanges();
      },
    });
  }

  filterByStatus(status: string): void {
    this.selectedStatus = status;
    this.applyFilter();
  }

  private applyFilter(): void {
    this.filteredBookings = !this.selectedStatus
      ? [...this.bookings]
      : this.bookings.filter((b) => b.status === this.selectedStatus);
  }

  // Hủy / đổi lịch cùng quy tắc: trước giờ hẹn ít nhất 24 giờ
  canCancel(item: any): boolean {
    if (!['PENDING', 'CONFIRMED'].includes(item.status)) return false;
    if (!item.appointmentDate || !item.startTime) return false;

    const appointmentDateTime = new Date(
      `${item.appointmentDate}T${item.startTime.slice(0, 5)}:00`,
    );
    const diffInHours = (appointmentDateTime.getTime() - Date.now()) / (1000 * 60 * 60);
    return diffInHours >= 24;
  }

  canReschedule(item: any): boolean {
    return this.canCancel(item);
  }

  cancelBooking(item: any): void {
    if (!this.canCancel(item)) {
      alert('Bạn chỉ có thể hủy lịch hẹn trước giờ thực hiện ít nhất 24 giờ.');
      return;
    }

    const reason = prompt(`Nhập lý do hủy lịch hẹn #${item.id} (không bắt buộc):`);
    if (reason === null) return;

    this.appointmentService.cancelAppointment(item.id, reason.trim()).subscribe({
      next: () => {
        alert('Đã hủy lịch hẹn thành công!');
        this.loadMyBookings();
      },
      error: (err) => alert(err?.error?.message || 'Không thể hủy lịch hẹn này!'),
    });
  }

  // ==================== ĐỔI LỊCH ====================

  openReschedule(item: any): void {
    this.reschedulingItem = item;
    this.rescheduleDate = item.appointmentDate;
    this.rescheduleTime = '';
    this.rescheduleError = '';
    this.rescheduleSlots = [];
    this.slotMap = new Map();
    this.isRescheduleOpen = true;
    this.loadSlots();
  }

  closeReschedule(): void {
    this.isRescheduleOpen = false;
    this.reschedulingItem = null;
  }

  onRescheduleDateChange(): void {
    this.rescheduleTime = '';
    this.loadSlots();
  }

  private toMinutes(t: string): number {
    const [h, m] = t.slice(0, 5).split(':').map(Number);
    return h * 60 + m;
  }

  /** Thời lượng lịch hẹn hiện tại (phút) = giờ kết thúc - giờ bắt đầu */
  private get duration(): number {
    const it = this.reschedulingItem;
    return it ? this.toMinutes(it.endTime) - this.toMinutes(it.startTime) : 60;
  }

  /**
   * Khung giờ trống do server tính. Không truyền staffId: nếu KTV cũ bận thì server tự chọn KTV khác,
   * nên khung vẫn đặt được miễn là còn ít nhất 1 KTV rảnh. excludeAppointmentId để lịch hiện tại không tự chặn mình.
   */
  private loadSlots(): void {
    const it = this.reschedulingItem;
    if (!it || !this.rescheduleDate) return;

    this.isLoadingSlots = true;
    this.availabilityService
      .getSlots({
        branchId: it.branchId,
        date: this.rescheduleDate,
        durationMinutes: this.duration,
        excludeAppointmentId: it.id,
      })
      .subscribe({
        next: (slots) => {
          this.slotMap = new Map(slots.map((s) => [s.time, s]));
          this.rescheduleSlots = slots.map((s) => s.time);
          this.isLoadingSlots = false;
          this.cdr.detectChanges();
        },
        error: () => {
          this.rescheduleSlots = [];
          this.isLoadingSlots = false;
          this.rescheduleError = 'Không tải được khung giờ trống, vui lòng thử lại';
          this.cdr.detectChanges();
        },
      });
  }

  isSlotPast(slot: string): boolean {
    return this.slotMap.get(slot)?.reason === 'PAST';
  }

  isSlotBusy(slot: string): boolean {
    const s = this.slotMap.get(slot);
    return !!s && !s.available && s.reason !== 'PAST';
  }

  submitReschedule(): void {
    if (!this.reschedulingItem || !this.rescheduleDate || !this.rescheduleTime) {
      this.rescheduleError = 'Vui lòng chọn ngày và giờ mới';
      return;
    }
    this.isRescheduling = true;
    this.rescheduleError = '';

    this.appointmentService
      .rescheduleAppointment(this.reschedulingItem.id, {
        appointmentDate: this.rescheduleDate,
        startTime: `${this.rescheduleTime}:00`,
      })
      .subscribe({
        next: () => {
          this.isRescheduling = false;
          this.closeReschedule();
          alert('Đã đổi lịch hẹn. Lịch sẽ chờ Lotus Spa xác nhận lại.');
          this.loadMyBookings();
        },
        error: (err) => {
          this.isRescheduling = false;
          this.rescheduleError = err?.error?.message || 'Không thể đổi lịch hẹn này!';
          this.cdr.detectChanges();
        },
      });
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
