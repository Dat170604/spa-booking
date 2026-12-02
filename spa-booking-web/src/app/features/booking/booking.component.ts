import { Component, OnDestroy, OnInit, ChangeDetectorRef } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormBuilder, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { Subject, Subscription, of } from 'rxjs';
import { catchError, debounceTime, switchMap, tap } from 'rxjs/operators';
import { BranchService } from '../../core/services/branch.service';
import { SpaServiceService } from '../../core/services/spa-service.service';
import { AppointmentService } from '../../core/services/appointment.service';
import { AvailabilityService } from '../../core/services/availability.service';
import { UserService } from '../../core/services/user.service';
import { AvailableSlot } from '../../core/models/availability.model';

@Component({
  selector: 'app-booking',
  standalone: true,
  imports: [CommonModule, ReactiveFormsModule, RouterModule],
  templateUrl: './booking.component.html',
})
export class BookingComponent implements OnInit, OnDestroy {
  bookingForm!: FormGroup;
  branches: any[] = [];
  services: any[] = [];
  staffList: any[] = [];

  selectedServiceIds: number[] = [];
  timeSlots: string[] = [];

  /** Trạng thái từng khung giờ do SERVER tính (giờ làm KTV, lịch đã có, nghỉ phép, sức chứa chi nhánh). */
  slotMap = new Map<string, AvailableSlot>();
  isLoadingSlots = false;

  minDate: string = new Date().toLocaleDateString('en-CA'); // YYYY-MM-DD theo giờ địa phương
  isSubmitting = false;
  errorMessage = '';

  private availabilityRefresh$ = new Subject<void>();
  private subscriptions = new Subscription();

  constructor(
    private fb: FormBuilder,
    private branchService: BranchService,
    private spaService: SpaServiceService,
    private appointmentService: AppointmentService,
    private availabilityService: AvailabilityService,
    private userService: UserService,
    private route: ActivatedRoute,
    private router: Router,
    private cdr: ChangeDetectorRef,
  ) {}

  ngOnInit(): void {
    this.minDate = new Date().toLocaleDateString('en-CA');

    this.initForm();
    this.generateTimeSlots();
    this.listenAvailability();
    this.loadInitialData();
  }

  ngOnDestroy(): void {
    this.subscriptions.unsubscribe();
  }

  private initForm(): void {
    this.bookingForm = this.fb.group({
      branchId: [null, Validators.required],
      staffId: [null],
      appointmentDate: [this.minDate, Validators.required],
      startTime: ['', Validators.required],
      notes: [''],
    });
  }

  /**
   * Gộp các thay đổi liên tiếp (chọn dịch vụ, đổi ngày...) thành 1 lần gọi, và huỷ lần gọi cũ
   * (switchMap) để kết quả cũ không đè kết quả mới.
   */
  private listenAvailability(): void {
    this.subscriptions.add(
      this.availabilityRefresh$
        .pipe(
          debounceTime(150),
          tap(() => {
            this.isLoadingSlots = true;
            this.cdr.detectChanges();
          }),
          switchMap(() => {
            const v = this.bookingForm.value;
            if (!v.branchId || !v.appointmentDate) {
              return of([] as AvailableSlot[]);
            }
            return this.availabilityService
              .getSlots({
                branchId: Number(v.branchId),
                date: v.appointmentDate,
                serviceIds: this.selectedServiceIds,
                durationMinutes: this.selectedServiceIds.length ? undefined : 30,
                staffId: v.staffId ? Number(v.staffId) : null,
              })
              .pipe(catchError(() => of([] as AvailableSlot[])));
          }),
        )
        .subscribe((slots) => {
          this.slotMap = new Map(slots.map((s) => [s.time, s]));
          this.isLoadingSlots = false;
          this.validateSelectedSlot();
          this.cdr.detectChanges();
        }),
    );
  }

  private refreshAvailability(): void {
    this.availabilityRefresh$.next();
  }

  private loadInitialData(): void {
    this.branchService.getActiveBranches().subscribe({
      next: (res: any) => {
        this.branches = res?.content || (Array.isArray(res) ? res : []);
        this.applyQueryParams();
        this.generateTimeSlots();
        this.cdr.detectChanges();
      },
    });

    this.spaService.getServices('', '', 0, 100).subscribe({
      next: (res: any) => {
        const list = res?.content || (Array.isArray(res) ? res : []);
        this.services = list.filter((s: any) => s.status === 'ACTIVE' || s.active === true);
        this.applyQueryParams();
        this.generateTimeSlots();
        this.cdr.detectChanges();
      },
    });
  }

  private applyQueryParams(): void {
    this.route.queryParams.subscribe((params) => {
      if (params['branchId']) {
        const bId = Number(params['branchId']);
        this.bookingForm.patchValue({ branchId: bId });
        this.loadStaffByBranch(bId);
        this.generateTimeSlots();
      }
      if (params['serviceId']) {
        const sId = Number(params['serviceId']);
        if (!this.selectedServiceIds.includes(sId)) {
          this.selectedServiceIds = [sId];
          this.generateTimeSlots();
        }
      }
      this.refreshAvailability();
    });
  }

  // Danh sách khung giờ cách nhau 30 phút theo giờ chi nhánh (hiển thị ngay, trạng thái trống lấy từ server)
  generateTimeSlots(): void {
    const branch = this.selectedBranch;
    const openStr = branch?.openTime ? branch.openTime.slice(0, 5) : '08:00';
    const closeStr = branch?.closeTime ? branch.closeTime.slice(0, 5) : '21:00';

    const startMinutes = this.toMinutes(openStr);
    const closeMinutes = this.toMinutes(closeStr);

    const serviceDuration = this.totalDuration > 0 ? this.totalDuration : 30;
    const lastPossibleStart = closeMinutes - serviceDuration;

    const slots: string[] = [];
    for (let m = startMinutes; m <= lastPossibleStart; m += 30) {
      slots.push(this.fromMinutes(m));
    }

    this.timeSlots = slots;
    this.validateSelectedSlot();
  }

  private toMinutes(timeStr: string): number {
    const [h, m] = timeStr.slice(0, 5).split(':').map(Number);
    return h * 60 + m;
  }

  private fromMinutes(totalMinutes: number): string {
    const hours = Math.floor(totalMinutes / 60);
    const mins = totalMinutes % 60;
    return `${hours.toString().padStart(2, '0')}:${mins.toString().padStart(2, '0')}`;
  }

  toggleService(serviceId: number): void {
    const index = this.selectedServiceIds.indexOf(serviceId);
    if (index > -1) {
      this.selectedServiceIds.splice(index, 1);
    } else {
      this.selectedServiceIds.push(serviceId);
    }
    this.generateTimeSlots();
    this.refreshAvailability(); // tổng thời lượng đổi -> khung trống đổi
  }

  isServiceSelected(serviceId: number): boolean {
    return this.selectedServiceIds.includes(serviceId);
  }

  onBranchChange(): void {
    const branchId = this.bookingForm.get('branchId')?.value;
    this.bookingForm.patchValue({ staffId: null, startTime: '' });
    this.slotMap = new Map();
    this.generateTimeSlots();

    if (branchId) {
      this.loadStaffByBranch(Number(branchId));
    } else {
      this.staffList = [];
    }
    this.refreshAvailability();
  }

  onStaffOrDateChange(): void {
    this.validateSelectedSlot();
    this.refreshAvailability();
  }

  // Khung đã qua hoặc quá sát giờ hiện tại (dưới 30 phút): tính ngay ở client cho phản hồi tức thì
  isSlotPast(slot: string): boolean {
    if (this.slotMap.get(slot)?.reason === 'PAST') return true;

    const selectedDate: string | null = this.bookingForm.get('appointmentDate')?.value;
    if (!selectedDate) return false;

    const now = new Date();
    const todayStr = now.toLocaleDateString('en-CA');

    if (selectedDate > todayStr) return false;
    if (selectedDate < todayStr) return true;

    const [hours, minutes] = slot.split(':').map(Number);
    const slotDateTime = new Date(
      now.getFullYear(),
      now.getMonth(),
      now.getDate(),
      hours,
      minutes,
      0,
    );
    return slotDateTime < new Date(now.getTime() + 30 * 60 * 1000);
  }

  // Khung không đặt được vì KTV bận/nghỉ/ngoài ca, hoặc cả chi nhánh đã kín (không chọn KTV)
  isSlotBusy(slot: string): boolean {
    const s = this.slotMap.get(slot);
    return !!s && !s.available && s.reason !== 'PAST';
  }

  /** Nhãn nhỏ hiển thị dưới giờ (đồng bộ với các trạng thái trong template). */
  slotLabel(slot: string): string {
    switch (this.slotMap.get(slot)?.reason) {
      case 'FULL':
        return 'Kín lịch';
      case 'NO_STAFF':
        return 'Chưa có KTV';
      case 'STAFF_OFF':
        return 'Ngoài ca';
      case 'STAFF_LEAVE':
        return 'KTV nghỉ';
      case 'STAFF_BUSY':
        return 'Đã bận';
      default:
        return 'Đã bận';
    }
  }

  // Nếu giờ đang chọn không còn hợp lệ (ngoài giờ mở cửa, đã qua, hết chỗ) thì tự bỏ chọn
  private validateSelectedSlot(): void {
    const currentSlot = this.bookingForm.get('startTime')?.value;
    if (
      currentSlot &&
      (!this.timeSlots.includes(currentSlot) ||
        this.isSlotBusy(currentSlot) ||
        this.isSlotPast(currentSlot))
    ) {
      this.bookingForm.patchValue({ startTime: '' });
    }
  }

  loadStaffByBranch(branchId: number): void {
    this.userService.getStaffByBranch(branchId).subscribe({
      next: (res: any) => {
        this.staffList = res?.content || (Array.isArray(res) ? res : []);
        this.cdr.detectChanges();
      },
      error: () => {
        this.staffList = [];
      },
    });
  }

  selectTimeSlot(time: string): void {
    if (this.isSlotBusy(time) || this.isSlotPast(time)) return;
    this.bookingForm.patchValue({ startTime: time });
  }

  get selectedBranch(): any {
    const id = Number(this.bookingForm.get('branchId')?.value);
    return this.branches.find((b) => b.id === id);
  }

  get selectedStaff(): any {
    const id = this.bookingForm.get('staffId')?.value;
    if (!id) return null;
    return this.staffList.find((st) => st.id === Number(id)) || null;
  }

  get selectedServicesList(): any[] {
    return this.services.filter((s) => this.selectedServiceIds.includes(s.id));
  }

  get totalDuration(): number {
    return this.selectedServicesList.reduce((sum, s) => sum + (s.durationMinutes || 0), 0);
  }

  get totalAmount(): number {
    return this.selectedServicesList.reduce((sum, s) => sum + (s.price || 0), 0);
  }

  submitBooking(): void {
    if (this.bookingForm.invalid || this.selectedServiceIds.length === 0) {
      this.bookingForm.markAllAsTouched();
      return;
    }

    this.isSubmitting = true;
    this.errorMessage = '';

    const formVal = this.bookingForm.value;
    const payload: any = {
      branchId: Number(formVal.branchId),
      serviceIds: this.selectedServiceIds,
      staffId: formVal.staffId ? Number(formVal.staffId) : null,
      appointmentDate: formVal.appointmentDate,
      startTime: formVal.startTime.length === 5 ? `${formVal.startTime}:00` : formVal.startTime,
      notes: formVal.notes,
    };

    this.appointmentService.createAppointment(payload).subscribe({
      next: () => {
        this.isSubmitting = false;
        alert('Đặt lịch thành công! Lotus Spa sẽ liên hệ xác nhận với bạn trong ít phút.');
        this.router.navigate(['/my-bookings']);
      },
      error: (err) => {
        this.isSubmitting = false;
        this.errorMessage = err?.error?.message || 'Không thể đặt lịch, vui lòng thử lại!';
        // Có thể vừa bị người khác đặt mất khung giờ -> tải lại trạng thái trống ngay
        if (err?.status === 409) {
          this.bookingForm.patchValue({ startTime: '' });
          this.refreshAvailability();
        }
        this.cdr.detectChanges();
      },
    });
  }
}
