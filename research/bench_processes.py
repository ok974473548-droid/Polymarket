"""1.40 (П17): время ответа сервера, пока процесс расчётов пересчитывает профили игроков — один процесс (KONTUR_PROCESSES=1) против двух.

    python research/bench_processes.py <папка с k.sqlite3> 1|2
"""
import os, sys, time, json, sqlite3, subprocess, http.client, statistics
S, mode = sys.argv[1], sys.argv[2]
db = f"{S}/k.sqlite3"
c = sqlite3.connect(db)
c.execute("INSERT OR REPLACE INTO service_state(name,value,updated) VALUES('scout:wanted','1',0)")
c.execute("INSERT OR REPLACE INTO service_state(name,value,updated) VALUES('scout:rescored','0',0)")
c.execute("DELETE FROM job_state"); c.commit(); c.close()
env = dict(os.environ, KONTUR_PROCESSES=mode)
p = subprocess.Popen([sys.executable, "app.py", "--port", "8799", "--db", db], env=env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
time.sleep(6)
lat = []
t_end = time.time() + 40
while time.time() < t_end:
    t = time.perf_counter()
    h = http.client.HTTPConnection("127.0.0.1", 8799, timeout=10); h.request("GET", "/api/session"); h.getresponse().read(); h.close()
    lat.append((time.perf_counter() - t) * 1000)
    time.sleep(0.05)
p.terminate(); p.wait(); time.sleep(3)
lat.sort()
print(f"{'один процесс' if mode=='1' else 'два процесса'}: запросов {len(lat)}, p50 {lat[len(lat)//2]:.1f} мс, p95 {lat[int(len(lat)*.95)]:.1f} мс, p99 {lat[int(len(lat)*.99)]:.1f} мс, макс {lat[-1]:.0f} мс")
