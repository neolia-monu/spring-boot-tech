{{/*
Expand the name of the chart.
*/}}
{{- define "nexuspay.name" -}}
{{- default .Chart.Name .Values.nameOverride | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Create a default fully qualified app name.
*/}}
{{- define "nexuspay.fullname" -}}
{{- if .Values.fullnameOverride }}
{{- .Values.fullnameOverride | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- $name := default .Chart.Name .Values.nameOverride }}
{{- if contains $name .Release.Name }}
{{- .Release.Name | trunc 63 | trimSuffix "-" }}
{{- else }}
{{- printf "%s-%s" .Release.Name $name | trunc 63 | trimSuffix "-" }}
{{- end }}
{{- end }}
{{- end }}

{{/*
Create chart name and version as used by the chart label.
*/}}
{{- define "nexuspay.chart" -}}
{{- printf "%s-%s" .Chart.Name .Chart.Version | replace "+" "_" | trunc 63 | trimSuffix "-" }}
{{- end }}

{{/*
Common labels shared across all resources.
*/}}
{{- define "nexuspay.labels" -}}
helm.sh/chart: {{ include "nexuspay.chart" . }}
app.kubernetes.io/part-of: nexuspay
app.kubernetes.io/managed-by: {{ .Release.Service }}
app.kubernetes.io/version: {{ .Chart.AppVersion | quote }}
{{- end }}

{{/*
Service-specific selector labels.
*/}}
{{- define "nexuspay.serviceSelectorLabels" -}}
app.kubernetes.io/name: {{ .serviceName }}
app.kubernetes.io/instance: {{ .releaseName }}
app: {{ .serviceName }}
{{- end }}

{{/*
ServiceAccount name.
*/}}
{{- define "nexuspay.serviceAccountName" -}}
{{- if .Values.serviceAccount.create }}
{{- default (include "nexuspay.fullname" .) .Values.serviceAccount.name }}
{{- else }}
{{- default "default" .Values.serviceAccount.name }}
{{- end }}
{{- end }}

{{/*
ConfigMap name.
*/}}
{{- define "nexuspay.configMapName" -}}
{{- printf "%s-shared-config" (include "nexuspay.fullname" .) | trunc 63 | trimSuffix "-" }}
{{- end }}
