ALTER TABLE public.clazz_attendance ADD COLUMN seat_layout jsonb;

CREATE TABLE public.clazz_attendance_room_layout (
    clazz_id bigint NOT NULL REFERENCES public.clazz(id) ON DELETE CASCADE,
    room varchar(64) NOT NULL,
    layout jsonb NOT NULL,
    PRIMARY KEY (clazz_id, room)
);
