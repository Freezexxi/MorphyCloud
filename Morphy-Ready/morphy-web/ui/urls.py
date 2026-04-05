# region Imports
from django.urls import path
from . import views
# endregion

# region URL Patterns
urlpatterns = [
    path("", views.index, name="index"),
    path("auth/me", views.auth_me, name="auth_me"),
    path("auth/register", views.auth_register, name="auth_register"),
    path("auth/login", views.auth_login, name="auth_login"),
    path("auth/logout", views.auth_logout, name="auth_logout"),
    path("auth/project/rename", views.auth_project_rename, name="auth_project_rename"),
    path("auth/project/delete", views.auth_project_delete, name="auth_project_delete"),
    path("auth/project/share", views.auth_project_share, name="auth_project_share"),
    path("auth/project/unshare", views.auth_project_unshare, name="auth_project_unshare"),
    path("auth/project/accept-share", views.auth_project_accept_share, name="auth_project_accept_share"),
    path("workflow/session/create", views.workflow_create_session, name="workflow_create_session"),
    path("workflow/session/load", views.workflow_load_session, name="workflow_load_session"),
    path("workflow/session/state", views.workflow_get_session_state, name="workflow_get_session_state"),
    path("workflow/session/replay", views.workflow_replay, name="workflow_replay"),
    path("workflow/session/start", views.workflow_start_job, name="workflow_start_job"),
    path("workflow/session/cancel", views.workflow_cancel_job, name="workflow_cancel_job"),
    path("workflow/session/clear-progress", views.workflow_clear_progress, name="workflow_clear_progress"),
    path("gcs/files", views.gcs_list_files, name="gcs_list_files"),
    path("gcs/files/upload", views.gcs_upload_file, name="gcs_upload_file"),
    path("gcs/files/download", views.gcs_download_file, name="gcs_download_file"),
    path("gcs/files/delete", views.gcs_delete_file, name="gcs_delete_file"),
]
# endregion
