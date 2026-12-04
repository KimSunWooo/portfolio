"""Create the first held-out synthetic incident suite before retrieving any results."""
import csv
import hashlib
import json
import sys
import subprocess
from pathlib import Path

out = Path(sys.argv[1])
out.mkdir(parents=True, exist_ok=False)
# New causes: DNS, TLS, disk, file descriptors, clock, proxy limit, CORS,
# pool exhaustion, garbage collection, compression, redirect, health probe.
incidents = [
 ('NameCache-431','DNS 변경 후 옛 서버 접속','JVM의 DNS 캐시가 이전 IP를 무기한 유지했다','Java DNS','networkaddress.cache.ttl을 60초로 제한하고 프로세스를 재시작했다.', '서버 주소를 바꿨는데 자바 앱만 이전 장비로 계속 가요', '다른 컴퓨터는 새 서버로 가는데 실행 중인 프로그램은 옛 주소를 기억해요'),
 ('TrustChain-562','인증서 체인 누락','프록시가 중간 인증서를 보내지 않아 클라이언트가 신뢰 경로를 만들지 못했다','Nginx TLS','중간 인증서를 포함한 fullchain 파일을 연결했다.', '브라우저에서는 열리는데 일부 클라이언트에서 발급자를 신뢰하지 못해요', '보안 연결에서 루트까지 이어지는 증명서가 하나 빠져 있어요'),
 ('InodeFull-623','작은 파일 누적으로 파일 생성 실패','임시 작은 파일이 쌓여 디스크 바이트 용량보다 inode가 먼저 소진됐다','Linux ext4','사용하지 않는 임시 파일을 정리하고 보존 기간을 제한했다.', '디스크 공간은 남는데 새 파일을 하나도 못 만들어요', '작은 파일이 너무 많아 파일 개수 한도에 걸렸어요'),
 ('SocketLeak-714','소켓 자원 누수','응답 스트림을 닫지 않아 프로세스의 열린 파일 디스크립터가 고갈됐다','Java HTTP','응답 스트림을 try-with-resources로 닫고 연결 누수를 제거했다.', '오래 실행하면 열린 핸들이 계속 늘어 새 연결을 못 받아요', '통신을 마친 뒤 자원을 반납하지 않아 프로세스가 한도에 걸려요'),
 ('ClockSkew-835','서버 시각 불일치','시스템 시계가 실제보다 빨라 서명 요청의 타임스탬프가 허용 범위를 벗어났다','Linux NTP','시간 동기화 데몬을 복구하고 시계 오차를 교정했다.', '방금 만든 서명인데 서버는 미래에서 온 요청이라고 거절해요', '장비 시간이 어긋나 요청 시각 검사에서 실패해요'),
 ('BodyLimit-946','큰 요청의 프록시 거절','프록시 요청 본문 크기 제한이 클라이언트 전송 크기보다 작았다','Nginx HTTP','client_max_body_size를 승인된 전송 상한과 맞췄다.', '작은 데이터는 되는데 큰 본문은 앱까지 도착하지 않아요', '요청 내용이 커지면 앞단 서버가 차단해요'),
 ('OriginGate-157','브라우저 사전 요청 거절','CORS 허용 출처에서 새 웹 도메인이 누락되어 OPTIONS 사전 요청이 거절됐다','Spring Security CORS','정확한 새 origin과 필요한 메서드를 허용 목록에 추가했다.', '같은 호출이 터미널에서는 되는데 새 사이트 브라우저에서만 막혀요', '다른 출처로 보내기 전 허가를 묻는 요청이 거절돼요'),
 ('PoolWait-268','DB 연결 풀 대기','느린 외부 API를 기다리는 동안 트랜잭션이 DB 연결을 점유해 풀이 고갈됐다','Spring HikariCP','외부 호출을 DB 트랜잭션 바깥으로 이동했다.', '외부 서비스가 느려지면 데이터베이스 연결을 빌리는 요청도 줄 서요', '조회가 끝났는데 원격 응답을 기다리느라 커넥션을 반납하지 않아요'),
 ('HeapPause-379','대형 객체 할당으로 응답 정지','큰 목록을 한 번에 메모리에 적재해 full GC 정지가 반복됐다','JVM GC','목록 처리를 스트리밍으로 바꾸고 한 번에 유지하는 객체 수를 줄였다.', '많은 항목을 읽을 때 쓰레기 수거 때문에 프로그램 전체가 잠깐 멈춰요', '거대한 배열을 계속 만들면서 메모리 정리 시간이 길어져요'),
 ('ZipHeader-482','압축 응답 헤더 불일치','프록시가 본문 압축을 해제하고도 Content-Encoding gzip 헤더를 남겼다','HTTP proxy','변환된 본문과 일치하도록 인코딩 헤더를 제거했다.', '실제 내용은 평문인데 브라우저는 압축 파일인 줄 알고 풀다가 실패해요', '중간 서버에서 이미 압축을 풀었는데 수신자가 또 풀려고 해요'),
 ('RedirectLoop-593','HTTPS 리다이렉트 반복','TLS 종료 뒤 전달된 프로토콜 헤더를 앱이 신뢰하지 않아 HTTPS 요청을 다시 리다이렉트했다','Nginx Spring','신뢰된 프록시의 X-Forwarded-Proto를 해석하도록 설정했다.', '보안 주소에 도착했는데 같은 보안 주소로 계속 돌아가요', '앞단에서 암호화를 끝낸 요청을 앱은 일반 연결로 오해해요'),
 ('ProbeRestart-684','기동 중 상태 검사로 재시작 반복','초기화보다 짧은 liveness 검사 유예 때문에 정상 기동 중인 컨테이너가 종료됐다','Kubernetes probes','startupProbe를 분리하고 초기화 시간에 맞는 실패 허용 횟수를 설정했다.', '아직 시작하는 중인데 죽었다고 판단해서 컨테이너를 계속 껐다 켜요', '준비에 오래 걸리는 앱이 상태 검사 유예가 끝나 매번 재시작해요'),
]
docs, queries = [], []
for i,(code,title,cause,stack,fix,q1,q2) in enumerate(incidents,201):
 docs.append(dict(id=i,title=title,error=code,situation=cause,stack=stack,resolution=fix))
 for group,q in [('exact',code),('particle',code+'에 대해 알려줘'),('semantic',q1),('semantic',q2)]:
  queries.append(dict(id=f'i{len(queries)+1:02}',group=group,question=q,expected_ids=str(i),rationale=cause))
for code,*_ in incidents[:6]:
 wrong=code[:-1]+str((int(code[-1])+1)%10)
 queries.append(dict(id=f'i{len(queries)+1:02}',group='negative',question=wrong,expected_ids='',rationale='이 식별자의 사건은 색인에 없다. 비슷한 번호의 사건은 정답이 아니다.'))
for q in ['국가별 접속 제한에서 해외 이용자를 허용하는 설정은?', '검색 결과에 욕설이 포함되지 않도록 사전을 적용하는 방법은?', '백업 파일을 랜섬웨어로부터 보호하는 불변 보관 정책은?', '동영상 재생에서 자막과 음성의 시간 차이를 맞추는 방법은?', '문서 편집 충돌을 CRDT로 병합하는 방법은?', '접근성 화면 낭독기에서 버튼 이름을 읽게 하는 방법은?']:
 queries.append(dict(id=f'i{len(queries)+1:02}',group='negative',question=q,expected_ids='',rationale='질문이 요구하는 해결책을 제공하는 사건이 없다.'))
for name,rows in [('corpus.tsv',docs),('queries.tsv',queries)]:
 with (out/name).open('w') as f:
  w=csv.DictWriter(f,fieldnames=list(rows[0]),delimiter='\t');w.writeheader();w.writerows(rows)
protocol={'version':2,'seed':20261204,'warmup_rounds':2,'repetitions':30,'concurrency':[1,4],
 'p95_ms':{'1':500,'4':1500},'allowed_errors':0,'allowed_fallbacks':0,
 'quality':'hybrid semantic Hit@3 > keyword; identifier Hit/MRR >= keyword; negative FP <= keyword',
 'limitations':'Synthetic authored holdout; 6 adjacent identifiers and 6 absent solutions. Not production distribution.',
 'model_revision':'614241f622f53c4eeff9890bdc4f31cfecc418b3','threshold':0.8470636,'rrf':60}
protocol['code_sha']=subprocess.check_output(['git','rev-parse','HEAD'],text=True).strip()
protocol['jar_sha256']=hashlib.sha256(Path('backend/build/libs/backend-api-0.0.1-SNAPSHOT.jar').read_bytes()).hexdigest()
(out/'protocol.json').write_text(json.dumps(protocol,indent=2)+'\n')
(out/'inputs.sha256').write_text(''.join(hashlib.sha256((out/n).read_bytes()).hexdigest()+'  '+n+'\n' for n in ['corpus.tsv','queries.tsv','protocol.json']))
print('Frozen 12 incidents / 60 queries:',out)
