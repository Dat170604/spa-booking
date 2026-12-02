import { Injectable, inject } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { environment } from '../../environments/environment';
import { WorkHourItem } from '../models/work-hour.model';

@Injectable({ providedIn: 'root' })
export class StaffWorkHourService {
  private http = inject(HttpClient);
  private apiUrl = `${environment.apiUrl}/staff-work-hours`;

  /** KTV xem giờ làm việc của chính mình */
  getMy(): Observable<WorkHourItem[]> {
    return this.http.get<WorkHourItem[]>(`${this.apiUrl}/my`);
  }

  /** Admin xem giờ làm việc của 1 KTV */
  getByStaff(staffId: number): Observable<WorkHourItem[]> {
    return this.http.get<WorkHourItem[]>(`${this.apiUrl}/${staffId}`);
  }

  /** Admin ghi đè toàn bộ giờ làm việc. Danh sách rỗng = bỏ cấu hình (làm theo giờ chi nhánh). */
  save(staffId: number, items: WorkHourItem[]): Observable<WorkHourItem[]> {
    return this.http.put<WorkHourItem[]>(`${this.apiUrl}/${staffId}`, { items });
  }
}
