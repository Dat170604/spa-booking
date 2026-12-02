export type SlotReason =
  | 'PAST' // đã qua / sát giờ hiện tại
  | 'NO_STAFF' // chi nhánh chưa có KTV
  | 'FULL' // hết KTV rảnh (khi để spa tự sắp xếp)
  | 'STAFF_OFF' // KTV ngoài giờ làm việc
  | 'STAFF_BUSY' // KTV đã có lịch
  | 'STAFF_LEAVE'; // KTV nghỉ phép

export interface AvailableSlot {
  time: string; // 'HH:mm'
  available: boolean;
  reason: SlotReason | null;
  freeStaff: number | null; // số KTV còn rảnh (chỉ khi không chọn KTV cụ thể)
}

export interface AvailabilityQuery {
  branchId: number;
  date: string; // YYYY-MM-DD
  serviceIds?: number[];
  durationMinutes?: number;
  staffId?: number | null;
  excludeAppointmentId?: number | null;
}
