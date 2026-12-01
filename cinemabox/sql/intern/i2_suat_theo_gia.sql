-- I2. Suất chiếu giá từ 90.000 đến 110.000 còn ghế (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;
select m.title as title, r.name as room_name, s.start_time as start_time, s.price as price
from showtimes s
join movies m on s.movie_id = m.id
join rooms r on s.room_id = r.id
where s.price between 90000 and 110000
  and s.available_seats >= 1
order by s.price desc, s.start_time asc;