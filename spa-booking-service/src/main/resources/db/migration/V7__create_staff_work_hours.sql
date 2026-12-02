-- Giờ làm việc hằng tuần của kỹ thuật viên (day_of_week theo ISO: 1 = Thứ 2 ... 7 = Chủ nhật)
-- KTV chưa có dòng nào => coi như làm theo giờ chi nhánh (tương thích dữ liệu cũ)
CREATE TABLE staff_work_hours (
                                  id BIGSERIAL PRIMARY KEY,
                                  staff_id BIGINT NOT NULL REFERENCES users(id) ON DELETE CASCADE,
                                  day_of_week SMALLINT NOT NULL CHECK (day_of_week BETWEEN 1 AND 7),
                                  start_time TIME NOT NULL,
                                  end_time TIME NOT NULL,
                                  CONSTRAINT uq_staff_work_hours UNIQUE (staff_id, day_of_week),
                                  CONSTRAINT chk_work_hours_range CHECK (end_time > start_time)
);

CREATE INDEX idx_staff_work_hours_staff ON staff_work_hours(staff_id);
