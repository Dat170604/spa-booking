import { Injectable, inject } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { AvailabilityQuery, AvailableSlot } from '../models/availability.model';

@Injectable({ providedIn: 'root' })
export class AvailabilityService {
  private http = inject(HttpClient);
  private apiUrl = `${environment.apiUrl}/availability`;

  /** Khung giờ trống của một chi nhánh trong một ngày (server tính sẵn, client chỉ hiển thị). */
  getSlots(q: AvailabilityQuery): Observable<AvailableSlot[]> {
    let params = new HttpParams().set('branchId', q.branchId).set('date', q.date);

    if (q.serviceIds && q.serviceIds.length > 0) {
      params = params.set('serviceIds', q.serviceIds.join(','));
    } else if (q.durationMinutes) {
      params = params.set('durationMinutes', q.durationMinutes);
    }
    if (q.staffId) params = params.set('staffId', q.staffId);
    if (q.excludeAppointmentId) params = params.set('excludeAppointmentId', q.excludeAppointmentId);

    return this.http.get<AvailableSlot[]>(`${this.apiUrl}/slots`, { params });
  }
}
