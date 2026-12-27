defmodule SyndicCoreWeb.PinController do
  use SyndicCoreWeb, :controller

  alias SyndicCore.Pin
  alias SyndicCore.Privacy
  alias SyndicCoreWeb.ErrorJSON

  def lookup(conn, %{"pin" => pin}) do
    case Pin.lookup_pin(conn.assigns.current_user, pin) do
      {:ok, user} ->
        json(conn, %{user: Privacy.public_user(user, conn.assigns.current_user)})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "pin_not_found"})
    end
  end

  def request_contact(conn, %{"pin" => pin}) do
    case Pin.request_contact(conn.assigns.current_user, pin) do
      {:ok, contact} ->
        conn
        |> put_status(:created)
        |> json(%{
          contact: %{
            id: contact.id,
            requester_id: contact.requester_id,
            recipient_id: contact.recipient_id,
            status: contact.status
          }
        })

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "pin_not_found"})

      {:error, :cannot_add_self} ->
        conn |> put_status(:unprocessable_entity) |> json(%{error: "cannot_add_self"})

      {:error, :blocked} ->
        conn |> put_status(:forbidden) |> json(%{error: "contact_blocked"})

      {:error, %Ecto.Changeset{} = changeset} ->
        conn
        |> put_status(:unprocessable_entity)
        |> json(%{errors: ErrorJSON.translate_errors(changeset)})
    end
  end

  def accept_contact(conn, %{"id" => contact_id}) do
    case Pin.accept_contact(conn.assigns.current_user, contact_id) do
      {:ok, contact} ->
        json(conn, %{
          contact: %{
            id: contact.id,
            requester_id: contact.requester_id,
            recipient_id: contact.recipient_id,
            status: contact.status,
            accepted_at: contact.accepted_at
          }
        })

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "contact_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def delete(conn, %{"id" => contact_id}) do
    case Pin.delete_contact(conn.assigns.current_user, contact_id) do
      {:ok, _contact} ->
        json(conn, %{success: true})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "contact_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def block(conn, %{"id" => contact_id}) do
    case Pin.block_contact(conn.assigns.current_user, contact_id) do
      {:ok, contact} ->
        json(conn, %{contact: %{id: contact.id, status: contact.status}})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "contact_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def unblock(conn, %{"id" => contact_id}) do
    case Pin.unblock_contact(conn.assigns.current_user, contact_id) do
      {:ok, contact} ->
        json(conn, %{contact: %{id: contact.id, status: contact.status}})

      {:error, :not_found} ->
        conn |> put_status(:not_found) |> json(%{error: "contact_not_found"})

      {:error, :forbidden} ->
        conn |> put_status(:forbidden) |> json(%{error: "forbidden"})
    end
  end

  def list_contacts(conn, _params) do
    viewer = conn.assigns.current_user
    contacts = Pin.list_contacts(viewer)

    json(conn, %{
      contacts:
        Enum.map(contacts, fn c ->
          %{
            id: c.id,
            status: c.status,
            blocked_by_id: c.blocked_by_id,
            accepted_at: c.accepted_at,
            requester: Privacy.public_user(c.requester, viewer),
            recipient: Privacy.public_user(c.recipient, viewer)
          }
        end)
    })
  end
end
