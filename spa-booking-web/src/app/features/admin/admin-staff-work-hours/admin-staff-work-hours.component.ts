import { ChangeDetectorRef, Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { UserService } from '../../../core/services/user.service';
import { StaffWorkHourService } from '../../../core/services/staff-work-hour.service';
import { WorkHourItem } from '../../../core/models/work-hour.model';

interface DayRow {
  dayOfWeek: number;
  label: string;
  enabled: boolean;
  startTime: string;
  endTime: string;
}

@Component({
  selector: 'app-admin-staff-work-hours',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './admin-staff-work-hours.component.html',
})
export class AdminStaffWorkHoursComponent implements OnInit {
  private userService = inject(UserService);
  private workHourService = inject(StaffWorkHourService);
  private cdr = inject(ChangeDetectorRef);

  staffList: any[] = [];
  selectedStaffId: number | null = null;
  isLoading = false;
  isSaving = false;
  errorMessage = '';
  successMessage = '';

  rows: DayRow[] = this.emptyRows();

  ngOnInit(): void {
    this.userService.searchUsers('', 'ROLE_STAFF', 0, 100).subscribe({
      next: (res) => {
        const list = res?.content || (Array.isArray(res) ? res : []);
        this.staffList = list.filter((u: any) => u.roles?.includes('ROLE_STAFF'));
        this.cdr.detectChanges();
      },
      error: (err) => {
        this.errorMessage = err.error?.message || 'Không thể tải danh sách kỹ thuật viên';
        this.cdr.detectChanges();
      },
    });
  }

  private emptyRows(): DayRow[] {
    const labels = ['Thứ 2', 'Thứ 3', 'Thứ 4', 'Thứ 5', 'Thứ 6', 'Thứ 7', 'Chủ nhật'];
    return labels.map((label, i) => ({
      dayOfWeek: i + 1,
      label,
      enabled: false,
      startTime: '08:00',
      endTime: '17:00',
    }));
  }

  onStaffChange(): void {
    this.errorMessage = '';
    this.successMessage = '';
    this.rows = this.emptyRows();
    if (!this.selectedStaffId) return;

    this.isLoading = true;
    this.workHourService.getByStaff(Number(this.selectedStaffId)).subscribe({
      next: (items) => {
        for (const item of items) {
          const row = this.rows.find((r) => r.dayOfWeek === item.dayOfWeek);
          if (row) {
            row.enabled = true;
            row.startTime = item.startTime.slice(0, 5);
            row.endTime = item.endTime.slice(0, 5);
          }
        }
        this.isLoading = false;
        this.cdr.detectChanges();
      },
      error: (err) => {
        this.errorMessage = err.error?.message || 'Không thể tải giờ làm việc';
        this.isLoading = false;
        this.cdr.detectChanges();
      },
    });
  }

  get configuredCount(): number {
    return this.rows.filter((r) => r.enabled).length;
  }

  applyToAllEnabled(source: DayRow): void {
    this.rows.forEach((r) => {
      if (r.enabled) {
        r.startTime = source.startTime;
        r.endTime = source.endTime;
      }
    });
  }

  save(): void {
    if (!this.selectedStaffId) return;
    this.errorMessage = '';
    this.successMessage = '';

    const items: WorkHourItem[] = [];
    for (const r of this.rows.filter((x) => x.enabled)) {
      if (!r.startTime || !r.endTime || r.endTime <= r.startTime) {
        this.errorMessage = `${r.label}: giờ kết thúc phải sau giờ bắt đầu`;
        return;
      }
      items.push({ dayOfWeek: r.dayOfWeek, startTime: r.startTime, endTime: r.endTime });
    }

    this.isSaving = true;
    this.workHourService.save(Number(this.selectedStaffId), items).subscribe({
      next: () => {
        this.successMessage =
          items.length === 0
            ? 'Đã bỏ cấu hình: kỹ thuật viên sẽ làm theo giờ mở cửa của chi nhánh.'
            : 'Đã lưu giờ làm việc hằng tuần.';
        this.isSaving = false;
        this.cdr.detectChanges();
      },
      error: (err) => {
        this.errorMessage = err.error?.message || 'Không thể lưu giờ làm việc';
        this.isSaving = false;
        this.cdr.detectChanges();
      },
    });
  }
}
