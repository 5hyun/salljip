{{- define "mompyeon.labels" -}}
app.kubernetes.io/part-of: mompyeon
app.kubernetes.io/managed-by: {{ .Release.Service }}
{{- end }}
{{- define "mompyeon.apiImage" -}}
{{ .Values.image.registry }}/{{ .Values.image.api.repository }}:{{ .Values.image.api.tag }}
{{- end }}
{{- define "mompyeon.webImage" -}}
{{ .Values.image.registry }}/{{ .Values.image.web.repository }}:{{ .Values.image.web.tag }}
{{- end }}
{{/* api·worker 공통 환경변수. 비밀값은 전부 Secret 참조, 없으면 빈 값(optional). */}}
{{- define "mompyeon.appEnv" -}}
- name: DATABASE_URL
  value: jdbc:postgresql://mompyeon-postgis:5432/{{ .Values.postgis.database }}
- name: DATABASE_USERNAME
  value: {{ .Values.postgis.user }}
- name: DATABASE_PASSWORD
  valueFrom: { secretKeyRef: { name: {{ .Values.secretName }}, key: POSTGRES_PASSWORD } }
- name: REDIS_HOST
  value: mompyeon-redis
- name: REDIS_PORT
  value: "6379"
- name: REDIS_HEALTH_ENABLED
  value: "false"
- name: CORS_ALLOWED_ORIGINS
  valueFrom: { secretKeyRef: { name: mompyeon-secrets, key: PUBLIC_BASE_URL, optional: true } }
- name: PUBLIC_BASE_URL
  valueFrom: { secretKeyRef: { name: mompyeon-secrets, key: PUBLIC_BASE_URL, optional: true } }
- name: DEV_LOGIN_ENABLED
  value: "false"
- name: COMMUNITY_UPLOAD_DIR
  value: /tmp/community-uploads
{{- range $k := list "MOLIT_API_KEY" "DATA_GO_KR_API_KEY" "VWORLD_API_KEY" "SEOUL_OPEN_DATA_KEY" "REB_API_KEY" "ECOS_API_KEY" "FINLIFE_API_KEY" "OPENAI_API_KEY" "ADMIN_TOKEN" "SESSION_SECRET" "PASSWORD_PEPPER" "PASSWORD_PEPPER_PREVIOUS" "PORTONE_STORE_ID" "PORTONE_IDENTITY_CHANNEL_KEY" "PORTONE_API_SECRET" "KAKAO_CLIENT_ID" "KAKAO_CLIENT_SECRET" "NAVER_LOGIN_CLIENT_ID" "NAVER_LOGIN_CLIENT_SECRET" "APPLE_CLIENT_ID" "APPLE_TEAM_ID" "APPLE_KEY_ID" "APPLE_PRIVATE_KEY" }}
- name: {{ $k }}
  valueFrom: { secretKeyRef: { name: {{ $.Values.secretName }}, key: {{ $k }}, optional: true } }
{{- end }}
{{- range $k, $v := .Values.api.extraEnv }}
- name: {{ $k }}
  value: {{ $v | quote }}
{{- end }}
{{- end }}
{{- define "mompyeon.otelEnv" -}}
{{- if .Values.api.otel.enabled }}
- name: JAVA_TOOL_OPTIONS
  value: "-javaagent:/app/otel/opentelemetry-javaagent.jar"
- name: OTEL_EXPORTER_OTLP_ENDPOINT
  value: {{ .Values.otelEndpoint }}
- name: OTEL_EXPORTER_OTLP_PROTOCOL
  value: http/protobuf
- name: OTEL_METRICS_EXPORTER
  value: none
- name: OTEL_LOGS_EXPORTER
  value: none
- name: OTEL_TRACES_SAMPLER
  value: parentbased_traceidratio
- name: OTEL_TRACES_SAMPLER_ARG
  value: "0.2"
{{- end }}
{{- end }}
