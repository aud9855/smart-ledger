# 🔐 로그인·접근 제한 적용 가이드

로그인한 **본인만** 가계부를 읽고 쓸 수 있게 합니다. 적용 전에는 앱에 들어 있는 공개 키만 알면 누구나 거래 내역을 보고 고칠 수 있습니다.

> **순서가 중요합니다.** 새 앱은 로그인해야 열리고, 예전 앱은 DB를 잠근 뒤 빈 화면이 됩니다.
> **계정 만들기 → 새 앱 배포·로그인 → DB 잠그기** 순서로 하세요. 거래 데이터는 바뀌지 않습니다.

## 1. 내 계정 만들기

[Supabase 콘솔](https://supabase.com/dashboard/project/uyafrivmhhyzicbnkhet)에서 합니다.

1. **Authentication → Users → Add user → Create new user**
   - 본인 이메일과 비밀번호를 넣고 **Auto Confirm User**를 켭니다.
   - 비밀번호는 다른 곳에서 쓰지 않는 12자 이상으로 정합니다. 화면 잠금(패턴·PIN)과 달리 인터넷에 노출되는 로그인입니다.
   - 계정은 **하나만** 만듭니다. 2개 이상이면 잠금 SQL이 멈춥니다.
2. **Authentication → Sign In / Providers → Allow new users to sign up**을 끕니다.
   - 다른 사람이 가입해도 데이터는 볼 수 없지만, 쓸모없는 계정이 생기지 않게 막아 둡니다.

## 2. 새 앱 배포 후 로그인

1. 이 기능이 들어간 코드를 `main`에 합치면 웹 앱(PWA)은 자동으로 배포되고 APK도 빌드됩니다.
2. 모든 기기를 새 버전으로 바꾸고 로그인합니다. 한 번 로그인하면 계속 유지됩니다.

| 기기 | 할 일 |
| :--- | :--- |
| 웹 앱(PWA) | 새로고침 후 로그인 |
| 안드로이드 앱 | 새 APK 설치 후 로그인 (알림 자동 등록도 함께 로그인됨) |
| PC 프로그램 | `npm run build:exe`로 새로 만든 EXE 실행 후 로그인 |

3. 거래 내역이 평소처럼 보이는지 확인합니다.

## 3. DB 잠그기

1. [SQL Editor](https://supabase.com/dashboard/project/uyafrivmhhyzicbnkhet/sql/new)에서 [`schema_auth.sql`](./schema_auth.sql) 전체를 실행합니다.
   - 계정이 없거나 2개 이상이면 아무것도 바꾸지 않고 오류로 멈춥니다.
2. 결과 표의 모든 줄이 `Ledger owner only`, `{authenticated}`인지 확인합니다. 다른 이름이 있으면 그 표는 아직 열려 있는 것입니다.
3. 앱에서 거래 내역이 그대로 보이고 새 거래가 저장되는지 확인합니다.

## 4. 잠겼는지 확인

로그인하지 않은 요청이 막히는지 PowerShell에서 확인합니다. 저장소 폴더에서 실행하세요.

```powershell
$cfg = @{}; Get-Content .env | Where-Object { $_ -match '^\w+=' } | ForEach-Object { $k, $v = $_ -split '=', 2; $cfg[$k] = $v.Trim('"') }
Invoke-RestMethod "$($cfg.VITE_SUPABASE_URL)/rest/v1/transactions?select=id&limit=1" -Headers @{ apikey = $cfg.VITE_SUPABASE_ANON_KEY }
```

- **아무것도 나오지 않으면** 잠긴 것입니다.
- `id`가 나오면 아직 열려 있습니다. 3번을 다시 확인하세요.

3일마다 도는 `keep_alive.yml`은 잠근 뒤에도 그대로 동작합니다(빈 목록을 받지만 DB는 깨어 있음).

## 되돌리기

로그인이 안 되는데 급히 써야 하면 SQL Editor에서 [`schema_auth_rollback.sql`](./schema_auth_rollback.sql)을 실행합니다.
**다시 누구나 볼 수 있는 상태가 되므로**, 문제를 해결한 뒤 `schema_auth.sql`을 꼭 다시 실행하세요.

## 자주 묻는 것

- **비밀번호를 잊었어요:** SQL Editor에서 새 비밀번호로 바꿉니다. 실행 후 SQL Editor에 남은 쿼리는 지우세요.

```sql
update auth.users
set encrypted_password = extensions.crypt('새 비밀번호', extensions.gen_salt('bf'))
where email = '내 이메일';
```

- **패턴이나 PIN을 잊었어요:** 잠금 화면 아래 **잊었어요 · 로그아웃**을 누르고 비밀번호로 로그인한 뒤 새로 정합니다.
- **잠금을 너무 자주 물어봐요:** 오른쪽 위 자물쇠 버튼 → **잠금 해제 유지 시간**을 늘립니다(기본 5분, 최대 30분). 패턴과 PIN 전환도 여기서 합니다.
- **지문으로 열고 싶어요 (안드로이드 앱):** 자물쇠 버튼 → **지문으로 열기**를 켜고 지문을 한 번 확인합니다. 휴대폰 설정에 지문이 등록되어 있어야 하고, 지문이 안 될 때는 패턴이나 PIN으로 열 수 있습니다.
- **휴대폰을 잃어버렸어요:** 비밀번호를 바꾸고, SQL Editor에서 `delete from auth.sessions;`를 실행하면 모든 기기가 로그아웃됩니다(이미 받은 접근 권한은 최대 1시간 남음).
- **자동 등록 화면에 "로그인이 풀렸습니다"가 떠요:** **다시 로그인하기**를 누르세요. 그동안의 거래는 휴대폰에 남아 있다가 로그인하면 등록됩니다.
- **나중에 새 표를 추가했어요:** `schema_auth.sql`의 표 목록에 이름을 추가하고 다시 실행합니다.
