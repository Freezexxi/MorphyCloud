"""
WSGI config for morphy_web project.

It exposes the WSGI callable as a module-level variable named ``application``.

For more information on this file, see
https://docs.djangoproject.com/en/6.0/howto/deployment/wsgi/
"""

# region Imports
import os

from django.core.wsgi import get_wsgi_application
# endregion

# region WSGI App
os.environ.setdefault('DJANGO_SETTINGS_MODULE', 'morphy_web.settings')

application = get_wsgi_application()
# endregion
