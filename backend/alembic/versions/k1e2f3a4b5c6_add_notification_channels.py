"""add_notification_channels

Revision ID: k1e2f3a4b5c6
Revises: j0d1e2f3a4b5
Create Date: 2026-12-05 00:15:00.000000
"""
from alembic import op
import sqlalchemy as sa
from sqlalchemy.dialects import postgresql

revision = "k1e2f3a4b5c6"
down_revision = "j0d1e2f3a4b5"
branch_labels = None
depends_on = None


def upgrade() -> None:
    op.create_table(
        "notification_preferences",
        sa.Column("id", postgresql.UUID(as_uuid=True), primary_key=True, nullable=False),
        sa.Column(
            "user_id",
            postgresql.UUID(as_uuid=True),
            sa.ForeignKey("users.id", ondelete="CASCADE"),
            nullable=False,
            unique=True,
        ),
        sa.Column("gmail_enabled", sa.Boolean(), server_default="true", nullable=False),
        sa.Column("gmail_address", sa.String(255), nullable=True),
        sa.Column("whatsapp_enabled", sa.Boolean(), server_default="true", nullable=False),
        sa.Column("whatsapp_phone", sa.String(32), nullable=True),
        sa.Column("events", postgresql.JSON(astext_type=sa.Text()), nullable=False),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column("updated_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
    )
    op.create_index("ix_notification_preferences_user_id", "notification_preferences", ["user_id"], unique=True)

    op.create_table(
        "notification_delivery_logs",
        sa.Column("id", postgresql.UUID(as_uuid=True), primary_key=True, nullable=False),
        sa.Column(
            "notification_id",
            postgresql.UUID(as_uuid=True),
            sa.ForeignKey("notifications.id", ondelete="SET NULL"),
            nullable=True,
        ),
        sa.Column(
            "user_id",
            postgresql.UUID(as_uuid=True),
            sa.ForeignKey("users.id", ondelete="CASCADE"),
            nullable=False,
        ),
        sa.Column("recipient_name", sa.String(255), nullable=True),
        sa.Column(
            "complaint_id",
            postgresql.UUID(as_uuid=True),
            sa.ForeignKey("complaints.id", ondelete="SET NULL"),
            nullable=True,
        ),
        sa.Column("complaint_number", sa.String(64), nullable=True),
        sa.Column("event_type", sa.String(64), server_default="status_resolution", nullable=False),
        sa.Column("channel", sa.String(32), nullable=False),
        sa.Column("recipient", sa.String(255), nullable=False),
        sa.Column("subject", sa.String(500), nullable=True),
        sa.Column("message_preview", sa.Text(), nullable=True),
        sa.Column("text_body", sa.Text(), nullable=True),
        sa.Column("html_body", sa.Text(), nullable=True),
        sa.Column("status", sa.String(32), server_default="queued", nullable=False),
        sa.Column("mode", sa.String(32), nullable=True),
        sa.Column("provider_message_id", sa.String(255), nullable=True),
        sa.Column("fallback_url", sa.Text(), nullable=True),
        sa.Column("error_message", sa.Text(), nullable=True),
        sa.Column("created_at", sa.DateTime(timezone=True), server_default=sa.func.now(), nullable=False),
        sa.Column("dispatched_at", sa.DateTime(timezone=True), nullable=True),
    )
    op.create_index("ix_notification_delivery_logs_notification_id", "notification_delivery_logs", ["notification_id"])
    op.create_index("ix_notification_delivery_logs_user_id", "notification_delivery_logs", ["user_id"])
    op.create_index("ix_notification_delivery_logs_complaint_id", "notification_delivery_logs", ["complaint_id"])
    op.create_index("ix_notification_delivery_logs_channel", "notification_delivery_logs", ["channel"])
    op.create_index("ix_notification_delivery_logs_status", "notification_delivery_logs", ["status"])
    op.create_index("ix_notification_delivery_logs_created_at", "notification_delivery_logs", ["created_at"])


def downgrade() -> None:
    op.drop_index("ix_notification_delivery_logs_created_at", table_name="notification_delivery_logs")
    op.drop_index("ix_notification_delivery_logs_status", table_name="notification_delivery_logs")
    op.drop_index("ix_notification_delivery_logs_channel", table_name="notification_delivery_logs")
    op.drop_index("ix_notification_delivery_logs_complaint_id", table_name="notification_delivery_logs")
    op.drop_index("ix_notification_delivery_logs_user_id", table_name="notification_delivery_logs")
    op.drop_index("ix_notification_delivery_logs_notification_id", table_name="notification_delivery_logs")
    op.drop_table("notification_delivery_logs")
    op.drop_index("ix_notification_preferences_user_id", table_name="notification_preferences")
    op.drop_table("notification_preferences")
