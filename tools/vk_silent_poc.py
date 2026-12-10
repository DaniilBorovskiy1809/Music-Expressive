#!/usr/bin/env python3
"""
PoC для VK Music OAuth.

Что делает:
1. Открывает официальный VK OAuth URL в браузере.
2. Ты авторизуешься.
3. Если редирект не сработал, на странице есть ссылка «здесь» —
   скопируй её целиком и вставь в этот скрипт.
4. Скрипт разберёт payload, получит anonymous token,
   попробует обменять silent_token на access_token
   и проверит токен через users.get / audio.search.

Токены в выводе маскируются. Секреты не сохраняются.

Запуск:
    python vk_silent_poc.py [code|token|silent_token]
"""

from __future__ import annotations

import json
import subprocess
import sys
import urllib.parse
import urllib.request
import uuid
import webbrowser
from typing import Any

CLIENT_ID = "51778446"
CLIENT_SECRET = "0MXTzxxS9D8rsEhBulsq"
REDIRECT_URI = "vk51778446://authorize"
API_VERSION = "5.199"
UUID_VALUE = str(uuid.uuid4())
DEVICE_ID = f"expressive-poc-{uuid.uuid4()}"
UA = (
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
)

def build_auth_url(response_type: str) -> str:
    return (
        "https://api.vk.com/oauth/authorize"
        f"?client_id={CLIENT_ID}"
        "&scope=audio%2Coffline"
        f"&redirect_uri={urllib.parse.quote(REDIRECT_URI, safe='')}"
        f"&response_type={urllib.parse.quote(response_type, safe='')}"
        "&display=mobile"
        f"&uuid={urllib.parse.quote(UUID_VALUE, safe='')}"
        f"&v={API_VERSION}"
        "&revoke=1"
    )


RESPONSE_TYPE = sys.argv[1].strip() if len(sys.argv) > 1 and sys.argv[1].strip() else "code"
AUTH_URL = build_auth_url(RESPONSE_TYPE)


def open_url(url: str) -> None:
    print("\nОткрываю VK OAuth в браузере:\n")
    print(url)
    print()
    try:
        subprocess.run(["termux-open-url", url], check=True)
        print("Открыл через termux-open-url.")
        return
    except Exception as exc:  # noqa: BLE001
        print(f"termux-open-url не сработал: {exc}")
    try:
        if webbrowser.open(url):
            print("Открыл через webbrowser.open.")
            return
    except Exception as exc:  # noqa: BLE001
        print(f"webbrowser.open не сработал: {exc}")
    print("Открой URL вручную.")


def http_json(
    url: str,
    *,
    data: dict[str, Any] | None = None,
    method: str | None = None,
) -> tuple[int, Any]:
    body = None
    headers = {
        "User-Agent": UA,
        "Accept": "application/json",
    }
    if data is not None:
        body = urllib.parse.urlencode(data, doseq=True).encode("utf-8")
        headers["Content-Type"] = "application/x-www-form-urlencoded; charset=UTF-8"
    req = urllib.request.Request(url, data=body, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8", errors="replace")
            status = resp.status
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        status = exc.code
    except Exception as exc:  # noqa: BLE001
        return 0, {"transport_error": repr(exc)}
    try:
        return status, json.loads(raw)
    except json.JSONDecodeError:
        return status, {"raw": raw}


def redact(value: Any, key: str = "") -> Any:
    if isinstance(value, dict):
        return {k: redact(v, k) for k, v in value.items()}
    if isinstance(value, list):
        return [redact(item, key) for item in value]
    if isinstance(value, str):
        lower = key.lower()
        if any(word in lower for word in ("token", "secret", "authorization", "hash")):
            if len(value) <= 12:
                return "***"
            return f"{value[:8]}…{value[-6:]} (len={len(value)})"
    return value


def show(label: str, obj: Any) -> None:
    print(f"\n--- {label} ---")
    print(json.dumps(redact(obj), ensure_ascii=False, indent=2))


def param_from_url(url: str, name: str) -> str | None:
    # Ищем и в query, и во fragment: VK использует оба варианта.
    for part in (url.split("#", 1)[1] if "#" in url else "", url.split("?", 1)[1].split("#", 1)[0] if "?" in url else ""):
        if not part:
            continue
        for pair in part.split("&"):
            key, _, value = pair.partition("=")
            if urllib.parse.unquote(key) == name:
                return urllib.parse.unquote(value)
    return None


def parse_payload(url: str) -> tuple[dict[str, Any] | None, dict[str, Any]]:
    result: dict[str, Any] = {}
    code = param_from_url(url, "code")
    access_token = param_from_url(url, "access_token")
    payload_raw = param_from_url(url, "payload")
    if code:
        result["code"] = code
    if access_token:
        result["access_token"] = access_token
    if not payload_raw:
        return None, result
    result["payload_raw_len"] = len(payload_raw)
    try:
        payload = json.loads(payload_raw)
    except json.JSONDecodeError as exc:
        result["payload_error"] = repr(exc)
        result["payload_preview"] = payload_raw[:300]
        return None, result
    return payload, result


def call_vk(method: str, params: dict[str, Any]) -> tuple[int, Any]:
    params = {**params, "v": API_VERSION}
    url = f"https://api.vk.com/method/{method}"
    return http_json(url, data=params, method="POST")


def get_anonym_token() -> tuple[str | None, Any]:
    url = (
        "https://api.vk.com/method/auth.getAnonymToken"
        f"?client_id={CLIENT_ID}"
        f"&client_secret={urllib.parse.quote(CLIENT_SECRET, safe='')}"
        f"&device_id={urllib.parse.quote(DEVICE_ID, safe='')}"
        f"&v={API_VERSION}"
    )
    status, data = http_json(url)
    token = (data.get("response") or {}).get("token") if isinstance(data, dict) else None
    return token, {"status": status, "body": data}


def try_token(token: str, label: str) -> None:
    show(f"{label}: users.get", call_vk("users.get", {"access_token": token}))
    show(f"{label}: audio.search", call_vk("audio.search", {
        "access_token": token,
        "q": "кино группа крови",
        "count": 1,
    }))


def try_autologin(silent_token: str, payload: dict[str, Any], anon: str) -> str | None:
    uuid_value = payload.get("uuid") or None
    attempts: list[tuple[str, dict[str, Any]]] = [
        (
            "POST access_token + uuid",
            {
                "silent_tokens": silent_token,
                "uuid": uuid_value or "",
                "access_token": anon,
            },
        ),
        (
            "POST access_token без uuid",
            {
                "silent_tokens": silent_token,
                "access_token": anon,
            },
        ),
        (
            "POST anonymous_token",
            {
                "silent_tokens": silent_token,
                "anonymous_token": anon,
            },
        ),
    ]

    for label, params in attempts:
        status, data = call_vk("auth.getAutologinCredentials", params)
        show(f"autologin: {label}", {"status": status, "body": data})
        if not isinstance(data, dict):
            continue
        response = data.get("response") or {}
        token_info = response.get("token_info") if isinstance(response, dict) else None
        if isinstance(token_info, dict):
            token = token_info.get("token")
            if isinstance(token, str) and token:
                print(f"\nНАЙДЕН token_info.token в варианте: {label}")
                return token
    return None


def try_check_silent_token(silent_token: str, payload: dict[str, Any], anon: str) -> str | None:
    """
    Официальный путь VK Music: POST https://<host>/check_silent_token.
    В APK это класс c05: token, uuid, skip, sid, validate_session,
    плюс anonymous_token/client_id или client_id/client_secret.
    """
    hosts = ("api.vk.com", "api.vk.ru")
    auth_variants = [
        ("anonymous_token", {"client_id": CLIENT_ID, "anonymous_token": anon}),
        ("client_secret", {"client_id": CLIENT_ID, "client_secret": CLIENT_SECRET}),
    ]
    uuid_value = payload.get("uuid") or ""
    for host in hosts:
        for auth_label, auth in auth_variants:
            params = {
                "token": silent_token,
                "uuid": uuid_value,
                "skip": "",
                "sid": "",
                "validate_session": "",
                "https": "1",
                "lang": "0",
                "v": API_VERSION,
                **auth,
            }
            status, data = http_json(
                f"https://{host}/check_silent_token",
                data=params,
                method="POST",
            )
            show(f"check_silent_token: {host} / {auth_label}", {"status": status, "body": data})
            token = extract_token(data)
            if token:
                print(f"\nНАЙДЕН access_token в check_silent_token: {host} / {auth_label}")
                return token
    return None


def extract_token(data: Any) -> str | None:
    if not isinstance(data, dict):
        return None
    for key in ("access_token", "token"):
        value = data.get(key)
        if isinstance(value, str) and value:
            return value
    response = data.get("response")
    if isinstance(response, dict):
        for key in ("access_token", "token"):
            value = response.get(key)
            if isinstance(value, str) and value:
                return value
        token_info = response.get("token_info")
        if isinstance(token_info, dict):
            value = token_info.get("token")
            if isinstance(value, str) and value:
                return value
    return None


def try_exchange_silent_auth_token(silent_token: str, uuid_value: str, anon: str) -> str | None:
    """Публичный метод VK API: auth.exchangeSilentAuthToken."""
    attempts = [
        ("anonymous_token", {"access_token": anon}),
        ("client_secret", {"access_token": CLIENT_SECRET}),
    ]
    for label, auth in attempts:
        params = {
            "v": API_VERSION,
            "token": silent_token,
            "uuid": uuid_value,
            **auth,
        }
        url = "https://api.vk.com/method/auth.exchangeSilentAuthToken?" + urllib.parse.urlencode(params)
        status, data = http_json(url)
        show(f"exchangeSilentAuthToken: {label}", {"status": status, "body": data})
        token = extract_token(data)
        if token:
            print(f"\nНАЙДЕН access_token в auth.exchangeSilentAuthToken: {label}")
            return token
    return None


def try_silent_profile(silent_token: str, uuid_value: str, anon: str) -> None:
    """Проверка silent_token через auth.getProfileInfoBySilentToken."""
    params = {
        "v": API_VERSION,
        "token": silent_token,
        "uuid": uuid_value,
        "access_token": anon,
    }
    url = "https://api.vk.com/method/auth.getProfileInfoBySilentToken?" + urllib.parse.urlencode(params)
    status, data = http_json(url)
    show("auth.getProfileInfoBySilentToken", {"status": status, "body": data})


def main() -> int:
    print("VK Music OAuth PoC")
    print("=" * 60)
    print(f"response_type={RESPONSE_TYPE}, uuid={UUID_VALUE}")
    open_url(AUTH_URL)
    print(
        "\n1. Авторизуйся в браузере.\n"
        "2. Если приложение не открылось автоматически, на странице VK есть\n"
        "   ссылка «здесь». Скопируй её целиком.\n"
        "3. Вставь сюда (Enter — выход):"
    )
    url = input("> ").strip()
    if not url:
        print("Пусто. Выход.")
        return 1

    payload, parsed = parse_payload(url)
    show("Разбор redirect", parsed)
    if payload is not None:
        show("Payload из кнопки «здесь»", payload)
    else:
        print("\nPayload не найден. Если есть code/access_token — попробуем их.")
        code = parsed.get("code")
        if code:
            status, data = http_json(
                "https://oauth.vk.com/access_token",
                data={
                    "client_id": CLIENT_ID,
                    "client_secret": CLIENT_SECRET,
                    "redirect_uri": REDIRECT_URI,
                    "code": code,
                },
                method="POST",
            )
            show("Обмен code через oauth.vk.com/access_token", {"status": status, "body": data})
            if isinstance(data, dict) and isinstance(data.get("access_token"), str):
                try_token(data["access_token"], "code-flow token")
        return 1

    silent_token = payload.get("token")
    if not isinstance(silent_token, str) or not silent_token:
        print("\nВ payload нет token — нечего обменивать.")
        return 1

    payload_uuid = payload.get("uuid")
    if not isinstance(payload_uuid, str) or not payload_uuid:
        payload_uuid = UUID_VALUE
        print(f"\nВ payload uuid пустой — использую сгенерированный: {payload_uuid}")

    # Сначала проверим, не является ли payload.token сразу access_token.
    try_token(silent_token, "payload.token напрямую")

    anon, anon_info = get_anonym_token()
    show("auth.getAnonymToken", anon_info)
    if not anon:
        print("\nНе удалось получить anonymous token. Дальше некуда.")
        return 1

    try_silent_profile(silent_token, payload_uuid, anon)

    access_token = try_exchange_silent_auth_token(silent_token, payload_uuid, anon)
    if not access_token:
        access_token = try_check_silent_token(silent_token, payload, anon)
    if not access_token:
        access_token = try_autologin(silent_token, payload, anon)
    if not access_token:
        print(
            "\nНе удалось получить access_token.\n"
            "Скорее всего silent_token истёк (TTL ~600 секунд) либо нужен\n"
            "дополнительный параметр VK ID. Вывод выше покажет точный ответ VK."
        )
        return 1

    show("Итоговый access_token (маскирован)", {"access_token": access_token})
    try_token(access_token, "итоговый токен")
    return 0


if __name__ == "__main__":
    sys.exit(main())